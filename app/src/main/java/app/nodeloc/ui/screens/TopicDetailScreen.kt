package app.nodeloc.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import app.nodeloc.data.SessionStore
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nodeloc.data.ApiException
import app.nodeloc.data.DiscourseApi
import app.nodeloc.data.SiteRepo
import app.nodeloc.data.model.PostDto
import app.nodeloc.data.model.TopicDetailDto
import app.nodeloc.ui.DetailArgs
import app.nodeloc.ui.components.Avatar
import app.nodeloc.ui.components.BadgeTitleText
import app.nodeloc.ui.components.CategoryDot
import app.nodeloc.ui.components.CookedText
import app.nodeloc.ui.components.LoadingMark
import app.nodeloc.ui.components.EditPostDialog
import app.nodeloc.ui.components.GifSearchSheet
import app.nodeloc.ui.components.LotteryCard
import app.nodeloc.ui.components.MarkdownAction
import app.nodeloc.ui.components.MarkdownEditingActions
import app.nodeloc.ui.components.MarkdownPreview
import app.nodeloc.ui.components.MarkdownToolbar
import app.nodeloc.ui.components.PostActionsSheet
import app.nodeloc.data.SessionRepo
import app.nodeloc.ui.components.PollCard
import app.nodeloc.ui.components.TagChip
import app.nodeloc.ui.theme.LocalNodelocColors
import app.nodeloc.util.hexColor
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.nodeloc.data.TopicScreenTracker
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.min

private sealed interface DetailState {
    data object Loading : DetailState
    /** [code] 为 0 表示非 HTTP 语义错误(网络中断等) */
    data class Error(val code: Int, val message: String) : DetailState
    data class Ready(val detail: TopicDetailDto, val nested: Boolean) : DetailState
}

private data class DisplayPost(val post: PostDto, val depth: Int, val isOp: Boolean = false)

private fun initiallyExpanded(posts: List<PostDto>): Set<Long> = buildSet {
    fun visit(post: PostDto) {
        val children = post.children.orEmpty()
        if (children.isNotEmpty()) add(post.id)
        children.forEach(::visit)
    }
    posts.forEach(::visit)
}

@Composable
fun TopicDetailScreen(
    args: DetailArgs,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
) {
    val nc = LocalNodelocColors.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var state by remember(args.id) { mutableStateOf<DetailState>(DetailState.Loading) }
    val viewer by SessionRepo.currentUser.collectAsState()
    val loggedIn = viewer != null
    var overrides by remember(args.id) { mutableStateOf<Map<Long, PostDto>>(emptyMap()) }
    var opPost by remember(args.id) { mutableStateOf<PostDto?>(null) }
    var roots by remember(args.id) { mutableStateOf<List<PostDto>>(emptyList()) }
    var nestedPage by remember(args.id) { mutableStateOf(0) }
    var nestedSort by remember(args.id) { mutableStateOf("best") }
    var hasMoreRoots by remember(args.id) { mutableStateOf(false) }
    var expandedPosts by remember(args.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var childrenByPost by remember(args.id) { mutableStateOf<Map<Long, List<PostDto>>>(emptyMap()) }
    var childPages by remember(args.id) { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    var childHasMore by remember(args.id) { mutableStateOf<Map<Long, Boolean>>(emptyMap()) }
    var childLoading by remember(args.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var reloading by remember(args.id) { mutableStateOf(false) }
    var loadingMore by remember(args.id) { mutableStateOf(false) }
    var loadError by remember(args.id) { mutableStateOf<String?>(null) }
    var reloadToken by remember(args.id) { mutableIntStateOf(0) }

    // 底部回复栏:Markdown 编辑器(工具栏+文本框)、发送中与发送失败文案
    val replyFocusRequester = remember(args.id) { FocusRequester() }
    var replyField by rememberSaveable(args.id, viewer?.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var replyToPostNumber by rememberSaveable(args.id, viewer?.id) { mutableIntStateOf(0) }
    var sending by remember(args.id) { mutableStateOf(false) }
    var replyError by remember(args.id) { mutableStateOf<String?>(null) }
    var gifSheetOpen by remember(args.id) { mutableStateOf(false) }
    var emojiSheetOpen by remember(args.id) { mutableStateOf(false) }
    var previewMode by remember(args.id) { mutableStateOf(false) }
    var previewHtml by remember(args.id) { mutableStateOf("") }
    var uploading by remember(args.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploading = true
            runCatching { app.nodeloc.ui.components.uploadEditorFile(context, uri) }
                .onSuccess { url -> replyField = MarkdownEditingActions.insertAttachment(replyField, url) }
                .onFailure { replyError = it.message ?: "上传失败，请稍后再试" }
            uploading = false
        }
    }

    /** 官网点击楼层"回复"按钮的行为:设置 reply_to_post_number 并聚焦编辑器，不插入 @ */
    fun replyToUser(username: String, postNumber: Int) {
        replyToPostNumber = postNumber
        runCatching { replyFocusRequester.requestFocus() }
    }

    fun sendReply() {
        val text = replyField.text.trim()
        if (text.isEmpty() || sending) return
        sending = true
        replyError = null
        scope.launch {
            runCatching { DiscourseApi.createPost(args.id, text, replyToPostNumber.takeIf { it > 0 }) }
                .onSuccess { result ->
                    replyField = TextFieldValue("")
                    replyToPostNumber = 0
                    previewMode = false
                    if (result.held) {
                        replyError = "已提交，等待审核"
                    } else {
                        reloadToken++
                        android.widget.Toast.makeText(context, "回复已发送", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                .onFailure { replyError = it.message ?: "发送失败，请稍后再试" }
            sending = false
        }
    }

    val displayPosts = remember(opPost, roots, expandedPosts, childrenByPost, overrides) {
        buildList {
            val shown = mutableSetOf<Long>()
            opPost?.let { add(DisplayPost(overrides[it.id] ?: it, 0, true)) }
            fun appendTree(nodes: List<PostDto>, depth: Int) {
                nodes.forEach { post ->
                    if (!shown.add(post.id)) return@forEach
                    add(DisplayPost(overrides[post.id] ?: post, depth))
                    if (post.id in expandedPosts) {
                        appendTree(childrenByPost[post.id] ?: post.children.orEmpty(), depth + 1)
                    }
                }
            }
            appendTree(roots, 0)
        }
    }

    suspend fun loadMoreRoots() {
        if (state !is DetailState.Ready) return
        if (loadingMore || reloading || !hasMoreRoots) return
        loadingMore = true
        loadError = null
        runCatching { DiscourseApi.nestedTopicPage(args.id, nestedPage, nestedSort) }.onSuccess { response ->
            val known = roots.associateBy { it.id }.toMutableMap()
            response.roots.forEach { known[it.id] = it }
            roots = known.values.toList()
            nestedPage = response.page
            nestedSort = response.effectiveSort
            hasMoreRoots = response.hasMoreRoots
            expandedPosts = expandedPosts + initiallyExpanded(response.roots)
        }.onFailure { loadError = it.message ?: "加载更多回复失败" }
        loadingMore = false
    }

    fun updatePost(updated: PostDto) {
        overrides = overrides + (updated.id to updated)
    }

    fun toggleChildren(item: DisplayPost) {
        if (reloading) return
        val post = item.post
        if (post.id in expandedPosts) {
            expandedPosts = expandedPosts - post.id
            return
        }
        if (childrenByPost.containsKey(post.id) || post.children != null) {
            expandedPosts = expandedPosts + post.id
            return
        }
        if (post.totalDescendantCount <= 0 || post.id in childLoading) return
        if (state !is DetailState.Ready) return
        childLoading = childLoading + post.id
        scope.launch {
            runCatching {
                DiscourseApi.nestedChildren(args.id, post.postNumber)
            }.onSuccess { response ->
                childrenByPost = childrenByPost + (post.id to response.children)
                childPages = childPages + (post.id to response.page)
                childHasMore = childHasMore + (post.id to response.hasMore)
                expandedPosts = expandedPosts + post.id + initiallyExpanded(response.children)
            }.onFailure { loadError = it.message ?: "加载回复串失败" }
            childLoading = childLoading - post.id
        }
    }

    fun loadMoreChildren(item: DisplayPost) {
        if (reloading) return
        val post = item.post
        if (post.id in childLoading) return
        if (state !is DetailState.Ready) return
        childLoading = childLoading + post.id
        scope.launch {
            runCatching {
                DiscourseApi.nestedChildren(
                    args.id, post.postNumber, after = childPages[post.id] ?: 0,
                )
            }.onSuccess { response ->
                val known = (childrenByPost[post.id] ?: post.children.orEmpty()).associateBy { it.id }.toMutableMap()
                response.children.forEach { known[it.id] = it }
                childrenByPost = childrenByPost + (post.id to known.values.toList())
                childPages = childPages + (post.id to response.page)
                childHasMore = childHasMore + (post.id to response.hasMore)
                expandedPosts = expandedPosts + initiallyExpanded(response.children)
            }.onFailure { loadError = it.message ?: "加载更多回复失败" }
            childLoading = childLoading - post.id
        }
    }

    LaunchedEffect(args.id, viewer?.id, reloadToken, nestedSort) {
        reloading = true
        if (state !is DetailState.Ready) state = DetailState.Loading
        loadingMore = false
        loadError = null
        try {
            val nested = DiscourseApi.topic(args.id, nestedSort)
            state = DetailState.Ready(nested.topic, true)
            opPost = nested.opPost
            roots = nested.roots
            nestedPage = nested.page
            hasMoreRoots = nested.hasMoreRoots
            expandedPosts = initiallyExpanded(nested.roots)
            overrides = emptyMap()
            childrenByPost = emptyMap()
            childPages = emptyMap()
            childHasMore = emptyMap()
            childLoading = emptySet()
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            state = DetailState.Error((error as? ApiException)?.code ?: 0, error.message ?: "网络错误")
        } finally { reloading = false }
    }

    LaunchedEffect(listState, displayPosts.size, hasMoreRoots, nestedSort, reloadToken, reloading) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { index ->
            if (index >= displayPosts.size - 4 && loadError == null) loadMoreRoots()
        }
    }

    // 阅读进度上报(screen-track):按 post_id 前缀从可见 LazyColumn item key 里解析出楼层号,
    // 每秒累加,满足条件时上报 PUT /topics/{id}/read。仅登录用户需要,官网匿名用户走本地缓存不上报。
    val postNumberById by rememberUpdatedState(
        remember(displayPosts) { displayPosts.associate { it.post.id to it.post.postNumber } }
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(args.id, viewer?.id, lifecycleOwner) {
        val session = SessionStore.token ?: return@DisposableEffect onDispose {}
        if (!loggedIn) return@DisposableEffect onDispose {}
        val tracker = TopicScreenTracker(args.id)
        var tickJob: Job? = null

        fun visiblePostNumbers(): Set<Int> =
            listState.layoutInfo.visibleItemsInfo.mapNotNullTo(mutableSetOf()) { info ->
                val key = info.key as? String
                val postId = key?.removePrefix("post-")?.toLongOrNull()
                postId?.let { postNumberById[it] }
            }

        suspend fun flushNow() {
            if (SessionStore.token != session) return
            val pending = tracker.drainPending() ?: return
            runCatching { DiscourseApi.postTopicTimings(args.id, pending.timingsMs, pending.topicTimeMs, session) }
                .onFailure { tracker.restore(pending) }
        }

        tickJob = scope.launch {
            while (true) {
                delay(1000)
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    tracker.tick(1000, visiblePostNumbers())
                    if (tracker.shouldFlush()) flushNow()
                }
            }
        }
        onDispose {
            tickJob?.cancel()
            // 离开详情页前做最后一次上报:Composable 已在销毁过程中,scope 即将被取消,
            // 这里特意脱离它的生命周期,确保这次收尾请求不会被半路打断。
            @OptIn(DelicateCoroutinesApi::class)
            GlobalScope.launch { flushNow() }
        }
    }

    var category by remember(args.id) { mutableStateOf<app.nodeloc.data.model.CategoryDto?>(null) }
    val categoryId = (state as? DetailState.Ready)?.detail?.categoryId ?: args.categoryId
    LaunchedEffect(categoryId) {
        category = SiteRepo.category(categoryId)
    }

    Column(Modifier.fillMaxSize().background(nc.background)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).background(nc.headerBg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = nc.onBackground)
            }
            Text(
                (state as? DetailState.Ready)?.detail?.title?.takeIf { it.isNotBlank() } ?: args.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = nc.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val detail = (state as? DetailState.Ready)?.detail
            if (loggedIn && detail != null) {
                var pending by remember(args.id, viewer?.id) { mutableStateOf(false) }
                val watching = detail.following
                IconButton(enabled = !pending && !reloading, onClick = {
                    pending = true
                    scope.launch {
                        try {
                            DiscourseApi.setTopicFollowing(args.id, !watching)
                            val current = state as? DetailState.Ready
                            if (current != null) state = current.copy(detail = current.detail.copy(following = !watching))
                            android.widget.Toast.makeText(context,
                                if (watching) "已取消关注" else "已关注，有新回复时将收到通知",
                                android.widget.Toast.LENGTH_SHORT).show()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.widget.Toast.makeText(context, e.message ?: "操作失败", android.widget.Toast.LENGTH_SHORT).show()
                        } finally { pending = false }
                    }
                }) {
                    if (pending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(if (watching) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                        if (watching) "取消关注话题" else "关注话题", tint = if (watching) nc.onSecondaryContainer else nc.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = nc.outlineVariant)

        Row(
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .background(nc.headerBg)
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryDot(category, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(category?.name ?: "", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = nc.onSurfaceVariant)
            (state as? DetailState.Ready)?.detail?.tags.orEmpty().forEach { tag ->
                Spacer(Modifier.width(7.dp))
                TagChip(tag.name)
            }
            Spacer(Modifier.width(12.dp))
            (state as? DetailState.Ready)?.detail?.let { detail ->
                Text(
                    "${(detail.postsCount - 1).coerceAtLeast(0)} 回复 · ${detail.views} 浏览",
                    style = MaterialTheme.typography.labelSmall,
                    color = nc.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(color = nc.outlineVariant)

        if (reloading && state is DetailState.Ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        when (val current = state) {
            DetailState.Loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingMark() }
            is DetailState.Error -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 32.dp),
                ) {
                    when {
                        // 无权访问(含未登录):对齐官网 forbidden 页的锁图标与文案层级
                        current.code == 403 || current.code == 401 -> {
                            Box(
                                Modifier.size(76.dp).background(nc.secondaryContainer, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(androidx.compose.ui.res.painterResource(app.nodeloc.R.drawable.ic_lock_lc), contentDescription = null, tint = nc.primary, modifier = Modifier.size(32.dp))
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                if (current.code == 401) "请先登录" else "无权访问该话题",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = nc.onBackground,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                current.message + "\n该话题可能需要登录或更高的会员等级才能查看",
                                style = MaterialTheme.typography.bodySmall,
                                color = nc.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(20.dp))
                            if (!loggedIn) Button(onClick = onOpenLogin) { Text("登录后查看") }
                            TextButton(onClick = onBack) { Text("返回列表", color = nc.primary) }
                        }
                        // 不存在或已删除:对齐官网 not_found 页文案
                        current.code == 404 -> {
                            Box(
                                Modifier.size(76.dp).background(nc.surfaceVariant, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Info, contentDescription = null, tint = nc.onSurfaceVariant, modifier = Modifier.size(30.dp))
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                "找不到页面",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = nc.onBackground,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "该话题不存在、已被删除或链接有误",
                                style = MaterialTheme.typography.bodySmall,
                                color = nc.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(20.dp))
                            TextButton(onClick = onBack) { Text("返回列表", color = nc.primary) }
                        }
                        else -> {
                            Text(current.message, color = nc.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { reloadToken++ }) { Text("重试", color = nc.primary) }
                                TextButton(onClick = onBack) { Text("返回列表", color = nc.primary) }
                            }
                        }
                    }
                }
            }
            is DetailState.Ready -> LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (displayPosts.isEmpty()) {
                    item(key = "empty-posts") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                            Text("暂无回复", color = nc.onSurfaceVariant)
                        }
                    }
                }
                items(displayPosts, key = { "post-${it.post.id}" }) { item ->
                    val post = item.post
                    val hasDescendants = post.totalDescendantCount > 0 || post.children.orEmpty().isNotEmpty() ||
                        childrenByPost[post.id].orEmpty().isNotEmpty()
                    PostItem(
                        item, current.nested, current.detail.isPostVoting, post.id in expandedPosts, hasDescendants,
                        post.id in childLoading, (childHasMore[post.id] ?: (post.directReplyCount > post.children.orEmpty().size)), loggedIn && current.detail.canReply,
                        { toggleChildren(item) }, { loadMoreChildren(item) },
                        onReactionUpdated = ::updatePost,
                        onOpenProfile = onOpenProfile,
                        sort = nestedSort,
                        onSort = { if (!reloading && !loadingMore && childLoading.isEmpty()) nestedSort = it },
                        onPostDeleted = { reloadToken++ },
                        onReply = ::replyToUser,
                    )
                    HorizontalDivider(color = nc.outlineVariant)
                }
                item(key = "pagination") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        if (loadingMore) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = nc.primary, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        } else if (hasMoreRoots) {
                            TextButton(onClick = { scope.launch { loadMoreRoots() } }) {
                                Text("继续加载回复", color = nc.primary)
                            }
                        } else Text("共 ${(current.detail.postsCount - 1).coerceAtLeast(0)} 条回复",
                            style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
                        loadError?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant) }
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 0.dp,
            modifier = Modifier.navigationBarsPadding().imePadding(),
        ) {
            if (loggedIn && (state as? DetailState.Ready)?.detail?.canReply == false) {
                Text("此话题暂时无法回复", color = nc.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(16.dp))
            } else when (loggedIn) {
                true -> {
                Column(Modifier.fillMaxWidth()) {
                    replyError?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        )
                    }
                    MarkdownToolbar(
                        onAction = { action ->
                            when (action) {
                                MarkdownAction.Gif -> if (app.nodeloc.data.GifSearch.configured) gifSheetOpen = true else filePicker.launch("image/gif")
                                MarkdownAction.Emoji -> emojiSheetOpen = true
                                MarkdownAction.TogglePreview -> {
                                    // 预览在本地渲染:官网 composer 也是客户端渲染,服务端没有预览端点
                                    previewHtml = if (previewMode) "" else MarkdownPreview.toHtml(replyField.text)
                                    previewMode = !previewMode
                                    replyError = null
                                }
                                MarkdownAction.Attachment -> filePicker.launch("*/*")
                                else -> replyField = MarkdownEditingActions.apply(action, replyField)
                            }
                        },
                        previewMode = previewMode,
                    )
                    if (uploading) {
                        Text("正在上传…", style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                    }
                    if (previewMode) {
                        CookedText(previewHtml, Modifier.fillMaxWidth().padding(16.dp))
                    } else Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                        // 显示正在回复的提示
                        if (replyToPostNumber > 0) {
                            val replyingToPost = displayPosts.map { it.post }.find { it.postNumber == replyToPostNumber }
                            replyingToPost?.let { replyPost ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "正在回复 @${replyPost.username}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = nc.primary
                                    )
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = { replyToPostNumber = 0 },
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "取消回复",
                                            tint = nc.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                        OutlinedTextField(
                            value = replyField,
                            onValueChange = { replyField = it },
                            placeholder = { Text("回复此话题…使用 Markdown 排版", color = nc.onSurfaceVariant) },
                            shape = RoundedCornerShape(21.dp),
                            maxLines = 8,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = nc.outlineVariant,
                                focusedBorderColor = nc.primary,
                            ),
                            modifier = Modifier.weight(1f).heightIn(min = 42.dp).focusRequester(replyFocusRequester),
                        )
                        Spacer(Modifier.width(10.dp))
                        FilledIconButton(
                            onClick = ::sendReply,
                            enabled = !sending && replyField.text.isNotBlank(),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = nc.primary,
                                contentColor = nc.onPrimary,
                            ),
                            modifier = Modifier.padding(bottom = 2.dp),
                        ) {
                            if (sending) {
                                CircularProgressIndicator(
                                    color = nc.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Send, "发送")
                            }
                        }
                        }
                    }
                    if (emojiSheetOpen) {
                        app.nodeloc.ui.components.EmojiPickerSheet(
                            onDismiss = { emojiSheetOpen = false },
                            onPick = { emoji -> replyField = MarkdownEditingActions.insertEmoji(replyField, emoji); emojiSheetOpen = false },
                        )
                    }
                    if (gifSheetOpen) {
                        GifSearchSheet(
                            onDismiss = { gifSheetOpen = false },
                            onPick = { gif ->
                                replyField = MarkdownEditingActions.insertGif(replyField, gif)
                                gifSheetOpen = false
                            },
                        )
                    }
                }
                }
                false -> {
                    // 未登录:整条回复栏作为登录引导
                    Surface(
                        onClick = onOpenLogin,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Lock, null, tint = nc.primary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "登录后即可回复",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = nc.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PostItem(
    item: DisplayPost,
    nestedMode: Boolean,
    postVoting: Boolean,
    expanded: Boolean,
    hasDescendants: Boolean,
    loadingChildren: Boolean,
    hasMoreChildren: Boolean,
    canReply: Boolean,
    onToggleChildren: () -> Unit,
    onLoadMoreChildren: () -> Unit,
    onReactionUpdated: (PostDto) -> Unit,
    onOpenProfile: (String) -> Unit,
    sort: String,
    onSort: (String) -> Unit,
    onPostDeleted: () -> Unit,
    onReply: (String, Int) -> Unit,
) {
    val post = item.post
    val nc = LocalNodelocColors.current
    val depth = if (nestedMode) min(item.depth, 5) else 0
    val railSpacing = 14.dp
    val railColor = nc.outlineVariant
    val railModifier = Modifier.drawBehind {
        val spacing = railSpacing.toPx()
        repeat(depth) { level ->
            val x = spacing * level + spacing / 2f
            drawLine(railColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(nc.surface)
            .then(railModifier)
            .padding(start = 16.dp + railSpacing * depth, end = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            if (nestedMode && hasDescendants && expanded) {
                IconButton(onClick = onToggleChildren, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.KeyboardArrowUp, "收起", tint = nc.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(4.dp))
            }
            // 官网行为:帖子流头像为动图(_2.gif),列表等位置为静态(_2.png)
            Avatar(
                post.username,
                SiteRepo.animatedAvatarUrl(post.avatarTemplate),
                if (depth > 0) 36.dp else 42.dp,
                modifier = Modifier.clickable { onOpenProfile(post.username) },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        post.nickname ?: post.username,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = nc.onBackground,
                        modifier = Modifier.weight(1f, fill = false).clickable { onOpenProfile(post.username) },
                    )
                    post.staffBadge?.let { badge ->
                        Spacer(Modifier.width(7.dp))
                        Box(Modifier.background(nc.adminBadge, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.5.dp)) {
                            Text(badge, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                                color = if (nc.background.luminance() > 0.5f) Color.White else Color(0xFF12100D))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(SiteRepo.relativeTime(post.createdAt), style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
                }
                post.userTitle?.takeIf { it.isNotBlank() }?.let { title ->
                    val badgeStyle = post.titleStyle
                    BadgeTitleText(title, badgeStyle, nc.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text((if (post.nickname != null) "u/${post.username} · " else "") + post.postNumber + " 楼", style = MaterialTheme.typography.labelSmall,
                        color = nc.onSurfaceVariant)
                    post.mobileSource?.takeIf { it.isNotBlank() }?.let { device ->
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .background(nc.surfaceVariant, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("来自 $device", style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
                        }
                    }
                }
                var original by remember(post.id) { mutableStateOf(false) }
                if (post.isLocalized) {
                    TextButton(onClick = { original = !original }) {
                        Text(if (original) "查看译文" else "已翻译 · 查看原文")
                    }
                }
                CookedText(
                    if (original) post.originalHtml ?: post.cooked else post.cooked,
                    Modifier.padding(top = 7.dp),
                    topicReferer = DiscourseApi.BASE + "/t/" + post.topicId,
                )
                post.polls.forEach { poll ->
                    key(poll.id) { PollCard(poll) { updated ->
                        onReactionUpdated(post.copy(polls = post.polls.map { if (it.id == updated.id) updated else it }))
                    } }
                }
                post.lottery?.let { lottery ->
                    LotteryCard(lottery, Modifier.padding(top = 10.dp))
                }
                var editOpen by remember(post.id) { mutableStateOf(false) }
                var actionsOpen by remember(post.id) { mutableStateOf(false) }
                key(post.id, canReply, postVoting) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 9.dp)) {
                        if (postVoting) {
                            VoteButton(post, onUpdated = onReactionUpdated)
                        }
                        if (canReply) {
                            Spacer(Modifier.width(if (postVoting) 22.dp else 14.dp))
                            IconButton(onClick = { onReply(post.username, post.postNumber) }, modifier = Modifier.size(20.dp)) {
                                Icon(Icons.AutoMirrored.Filled.Reply, "回复", tint = nc.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(Modifier.width(22.dp))
                        IconButton(onClick = { actionsOpen = true }, modifier = Modifier.size(20.dp)) {
                            Icon(Icons.Filled.MoreHoriz, "更多操作", tint = nc.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                if (actionsOpen) {
                    PostActionsSheet(
                        post = post,
                        onDismiss = { actionsOpen = false },
                        onEdit = { editOpen = true },
                        onUpdated = onReactionUpdated,
                        onNeedsReload = { actionsOpen = false; onPostDeleted() },
                    )
                }
                if (editOpen) {
                    EditPostDialog(
                        post = post,
                        onDismiss = { editOpen = false },
                        onEdited = { updated ->
                            editOpen = false
                            onReactionUpdated(updated)
                        },
                    )
                }
            }
        }
        if (item.isOp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("best" to "最佳", "new" to "最新", "old" to "最早").forEach { (value, label) ->
                    FilterChip(selected = value == sort, onClick = { onSort(value) }, label = { Text(label) })
                }
            }
        }
        if (nestedMode && hasDescendants && !expanded) {
            Surface(onClick = onToggleChildren, shape = RoundedCornerShape(9.dp), color = nc.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.KeyboardArrowDown, null, tint = nc.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("展开 ${post.totalDescendantCount.coerceAtLeast(post.directReplyCount)} 条回复",
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = nc.primary)
                    if (loadingChildren) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(color = nc.primary, strokeWidth = 1.5.dp, modifier = Modifier.size(14.dp)) }
                }
            }
        }
        if (nestedMode && expanded && hasMoreChildren) {
            TextButton(onClick = onLoadMoreChildren, enabled = !loadingChildren) {
                Text(if (loadingChildren) "加载中…" else "加载更多此回复串", color = nc.primary)
            }
        }
    }
}

@Composable
private fun VoteButton(post: PostDto, onUpdated: (PostDto) -> Unit) {
    val nc = LocalNodelocColors.current
    val scope = rememberCoroutineScope()
    var voting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val currentDirection = post.postVotingUserVotedDirection

    fun vote(direction: String) {
        if (voting) return
        val remove = currentDirection == direction
        voting = true
        scope.launch {
            runCatching { DiscourseApi.votePost(post.id, direction, remove) }
                .onSuccess { result ->
                    onUpdated(post.copy(
                        postVotingVoteCount = result.upvotes - result.downvotes,
                        postVotingUserVotedDirection = app.nodeloc.data.v1.direction(result.viewerVote),
                    ))
                }.onFailure {
                    android.widget.Toast.makeText(context, it.message ?: "投票失败", android.widget.Toast.LENGTH_SHORT).show()
                }
            voting = false
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(
            onClick = { vote("up") },
            enabled = !voting,
            modifier = Modifier.size(20.dp),
        ) {
            Icon(
                ArrowBigUp,
                contentDescription = "顶",
                tint = if (currentDirection == "up") nc.primary else nc.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        Text(
            text = post.postVotingVoteCount.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = nc.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
        )

        IconButton(
            onClick = { vote("down") },
            enabled = !voting,
            modifier = Modifier.size(20.dp),
        ) {
            Icon(
                ArrowBigDown,
                contentDescription = "降",
                tint = if (currentDirection == "down") MaterialTheme.colorScheme.error else nc.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * 粗箭头向上图标（与官网一致）
 * 基于官网 SVG: arrow-big-up
 */
private val ArrowBigUp: ImageVector
    get() = ImageVector.Builder(
        name = "ArrowBigUp",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            // M9 19a1 1 0 0 0 1 1h4a1 1 0 0 0 1-1v-6a1 1 0 0 1 1-1h3.293a.707.707 0 0 0 .5-1.207l-7.086-7.086a1 1 0 0 0-1.414 0l-7.086 7.086a.707.707 0 0 0 .5 1.207H8a1 1 0 0 1 1 1z
            moveTo(9f, 19f)
            arcTo(1f, 1f, 0f, false, false, 10f, 20f)
            horizontalLineTo(14f)
            arcTo(1f, 1f, 0f, false, false, 15f, 19f)
            verticalLineTo(13f)
            arcTo(1f, 1f, 0f, false, true, 16f, 12f)
            horizontalLineTo(19.293f)
            arcTo(0.707f, 0.707f, 0f, false, false, 19.793f, 10.793f)
            lineTo(12.707f, 3.707f)
            arcTo(1f, 1f, 0f, false, false, 11.293f, 3.707f)
            lineTo(4.207f, 10.793f)
            arcTo(0.707f, 0.707f, 0f, false, false, 4.707f, 12f)
            horizontalLineTo(8f)
            arcTo(1f, 1f, 0f, false, true, 9f, 13f)
            close()
        }
    }.build()

/**
 * 粗箭头向下图标（与官网一致）
 * 基于官网 SVG: arrow-big-down
 */
private val ArrowBigDown: ImageVector
    get() = ImageVector.Builder(
        name = "ArrowBigDown",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            // M9 5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v6a1 1 0 0 0 1 1h3.293a.707.707 0 0 1 .5 1.207l-7.086 7.086a1 1 0 0 1-1.414 0l-7.086-7.086a.707.707 0 0 1 .5-1.207H8a1 1 0 0 0 1-1z
            moveTo(9f, 5f)
            arcTo(1f, 1f, 0f, false, true, 10f, 4f)
            horizontalLineTo(14f)
            arcTo(1f, 1f, 0f, false, true, 15f, 5f)
            verticalLineTo(11f)
            arcTo(1f, 1f, 0f, false, false, 16f, 12f)
            horizontalLineTo(19.293f)
            arcTo(0.707f, 0.707f, 0f, false, true, 19.793f, 13.207f)
            lineTo(12.707f, 20.293f)
            arcTo(1f, 1f, 0f, false, true, 11.293f, 20.293f)
            lineTo(4.207f, 13.207f)
            arcTo(0.707f, 0.707f, 0f, false, true, 4.707f, 12f)
            horizontalLineTo(8f)
            arcTo(1f, 1f, 0f, false, false, 9f, 11f)
            close()
        }
    }.build()
