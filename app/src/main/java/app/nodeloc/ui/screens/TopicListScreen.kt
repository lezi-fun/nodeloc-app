package app.nodeloc.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.nodeloc.R
import app.nodeloc.data.*
import app.nodeloc.data.model.*
import app.nodeloc.data.v1.*
import app.nodeloc.ui.components.*
import app.nodeloc.ui.theme.LocalNodelocColors
import app.nodeloc.util.absoluteUrl
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Held above the navigation stack. Each feed owns both its scroll position and
 * the continuation that belongs to the last successfully committed page. */
class HomeState {
    var selected by mutableStateOf(FeedQuery(Feed.Recommended))
    var filterName by mutableStateOf("")
    private val feeds = mutableMapOf<FeedQuery, ReadingList>()
    fun list(query: FeedQuery) = feeds.getOrPut(query) { ReadingList(query) }

    fun invalidateJoined() { feeds.remove(FeedQuery(Feed.Joined)) }

    fun filter(node: String? = null, tag: String? = null, label: String = "") {
        feeds.keys.removeAll { it.node != null || it.tag != null }
        filterName = label
        selected = FeedQuery(Feed.Latest, node, tag)
    }
}

class ReadingList(val query: FeedQuery) {
    val position = LazyListState()
    var rows by mutableStateOf<List<TopicDto>>(emptyList())
        private set
    var next by mutableStateOf<PageKey?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var refreshFailed by mutableStateOf(false)
        private set
    var newCount by mutableIntStateOf(0)

    suspend fun load(reset: Boolean, fetch: suspend (FeedQuery, PageKey?) -> FeedPage = DiscourseApi::feed) {
        if (loading || (!reset && next == null)) return
        loading = true
        refreshFailed = false
        refreshing = reset && loaded
        error = null
        try {
            val result = fetch(query, if (reset) null else next)
            val combined = if (reset) result.topics else rows + result.topics
            val distinct = combined.distinctBy { it.savedPostId ?: it.id }
            next = result.next.takeUnless { distinct.isEmpty() || (!reset && distinct.size == rows.size) }
            rows = distinct
            loaded = true
            if (reset) newCount = 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            refreshFailed = reset && rows.isNotEmpty()
            error = e.message ?: "请求失败，请重试"
        } finally {
            loading = false
            refreshing = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicListScreen(
    home: HomeState,
    compact: Boolean,
    images: Boolean,
    onOpenTopic: (TopicDto) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenCreateTopic: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenNotificationTopic: (Long) -> Unit,
    onOpenChat: () -> Unit,
) {
    val nc = LocalNodelocColors.current
    val scope = rememberCoroutineScope()
    val me by SessionRepo.currentUser.collectAsState()
    val today = LocalDate.now().toString()
    var checkinLoading by remember { mutableStateOf(false) }
    var checkinDone by remember(me?.id, today) { mutableStateOf(me?.let { SessionStore.isCheckedIn(it.id, today) } == true) }
    val snackbar = remember { SnackbarHostState() }
    val selected = home.selected
    val filtered = selected.node != null || selected.tag != null
    val tabs = Feed.entries.filter { me != null || it !in listOf(Feed.Joined, Feed.Saved) }
    val tabState = rememberLazyListState()
    LaunchedEffect(me?.id, today) {
        if (me != null) runCatching { DiscourseApi.checkedIn() }.onSuccess { checkinDone = it }
    }
    LaunchedEffect(selected) {
        val index = tabs.indexOf(selected.feed)
        if (!filtered && index >= 0 && tabState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            tabState.animateScrollToItem(index)
        }
    }
    Box(Modifier.fillMaxSize().background(nc.background)) {
        Column(Modifier.fillMaxSize()) {
            OfficialTopBar(onOpenDrawer, onOpenSearch, onOpenLogin, onOpenNotifications,
                onOpenNotificationTopic, onOpenChat, checkinLoading, checkinDone) {
                val user = me
                if (!checkinLoading && !checkinDone && user != null) {
                    checkinLoading = true
                    scope.launch {
                        val message = runCatching { DiscourseApi.checkIn() }.fold({
                            checkinDone = true
                            SessionStore.markCheckedIn(user.id, it.userDate ?: today)
                            "签到成功，获得 ${it.points} 能量"
                        }, { it.message ?: "签到失败，请稍后再试" })
                        checkinLoading = false
                        snackbar.showSnackbar(message)
                    }
                }
            }
            if (filtered) {
                Row(Modifier.fillMaxWidth().background(nc.headerBg).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(home.filterName, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = nc.onSurface)
                    val node = selected.node
                    if (node != null && me != null) key(node) {
                        var joined by remember { mutableStateOf<Boolean?>(null) }
                        var busy by remember { mutableStateOf(false) }
                        var confirm by remember { mutableStateOf(false) }
                        LaunchedEffect(node) { joined = SiteRepo.categories().values.find { it.slug == node }?.joined }
                        fun setJoined(value: Boolean) {
                            busy = true
                            scope.launch {
                                runCatching { DiscourseApi.setMembership(node, value) }
                                    .onSuccess { joined = value; home.invalidateJoined() }
                                    .onFailure { snackbar.showSnackbar(it.message ?: "操作失败") }
                                busy = false
                            }
                        }
                        if (joined != null) TextButton(enabled = !busy, onClick = {
                            if (joined == true) confirm = true else setJoined(true)
                        }) { Text(if (busy) "处理中…" else if (joined == true) "已加入" else "加入节点") }
                        if (confirm) AlertDialog(
                            onDismissRequest = { confirm = false },
                            title = { Text("退出「${home.filterName}」？") },
                            confirmButton = { TextButton(onClick = { confirm = false; setJoined(false) }) { Text("退出节点") } },
                            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
                        )
                    }
                    TextButton(onClick = { home.filterName = ""; home.selected = FeedQuery(Feed.Recommended) }) { Text("清除筛选") }
                }
            } else LazyRow(
                state = tabState, modifier = Modifier.fillMaxWidth().background(nc.headerBg),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(tabs, key = { it.name }) { feed ->
                    val active = selected.feed == feed
                    val bg by animateColorAsState(if (active) nc.secondaryContainer else nc.headerBg, label = "tab")
                    Surface(selected = active, shape = CircleShape, color = bg, onClick = {
                        if (active) scope.launch { home.list(selected).position.animateScrollToItem(0) }
                        else home.selected = FeedQuery(feed)
                    }) {
                        Text(feed.label, color = if (active) nc.onSecondaryContainer else nc.onSurfaceVariant,
                            style = MaterialTheme.typography.titleSmall, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp))
                    }
                }
            }
            AnimatedContent(targetState = selected, modifier = Modifier.weight(1f),
                transitionSpec = {
                    val direction = if (targetState.feed.ordinal >= initialState.feed.ordinal) 1 else -1
                    (slideInHorizontally(tween(210)) { direction * it / 10 } + fadeIn(tween(180))) togetherWith fadeOut(tween(110))
                }, label = "feed") { query ->
                FeedContent(remember(home, query) { home.list(query) }, compact, images, onOpenTopic)
            }
        }
        if (me != null) FloatingActionButton(
            onClick = onOpenCreateTopic, shape = CircleShape, containerColor = nc.primary,
            contentColor = nc.onPrimary, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Filled.Add, "新建话题") }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedContent(list: ReadingList, compact: Boolean, images: Boolean, open: (TopicDto) -> Unit) {
    val nc = LocalNodelocColors.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    val nearEnd by remember(list) { derivedStateOf {
        val info = list.position.layoutInfo
        info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 5
    } }
    LaunchedEffect(list) {
        if (!list.loaded || list.query.feed == Feed.Saved) list.load(true)
    }
    LaunchedEffect(list) {
        snapshotFlow { if (nearEnd && !list.loading && list.error == null) list.next else null }
            .collect { if (it != null) list.load(false) }
    }
    LaunchedEffect(list, lifecycle) {
        if (list.query.feed !in listOf(Feed.Latest, Feed.Fresh)) return@LaunchedEffect
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(60_000)
                if (!list.loading && list.loaded) {
                    val first = list.rows
                    runCatching { DiscourseApi.feed(list.query) }.onSuccess { result ->
                        if (first === list.rows) {
                            val known = first.mapTo(hashSetOf()) { it.id }
                            list.newCount = result.topics.count { it.id !in known }
                        }
                    }
                }
            }
        }
    }

    fun refresh() {
        scope.launch {
            list.load(true)
            if (list.error == null) list.position.scrollToItem(0)
        }
    }
    PullToRefreshBox(isRefreshing = list.refreshing, onRefresh = ::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(state = list.position, modifier = Modifier.widthIn(max = 800.dp).fillMaxSize().align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp)) {
            if (list.rows.isEmpty()) item {
                Column(Modifier.fillParentMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    if (list.loading || (!list.loaded && list.error == null)) LoadingMark() else {
                        Text(list.error ?: when (list.query.feed) {
                            Feed.Saved -> "还没有收藏，在帖子菜单中点「收藏」即可保存"
                            Feed.Joined -> "加入节点后，这里会显示节点动态"
                            else -> "这里暂时没有话题"
                        }, color = nc.onSurfaceVariant)
                        TextButton(onClick = ::refresh) { Text("重新加载") }
                    }
                }
            }
            items(list.rows, key = { it.savedPostId ?: it.id }) { topic ->
                TopicRow(topic, compact, images) { open(topic) }
            }
            if (list.rows.isNotEmpty()) item(key = "more") {
                Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                    when {
                        list.loading && !list.refreshing -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        list.error != null && !list.refreshFailed -> TextButton(onClick = { scope.launch { list.load(false) } }) {
                            Text("${list.error} · 重试")
                        }
                        list.next == null -> Text("已经到底了", style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
                    }
                }
            }
        }
        AnimatedVisibility(list.newCount > 0 || list.refreshFailed, modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)) {
            Button(onClick = ::refresh) {
                Text(if (list.refreshFailed) "刷新失败，点此重试" else "查看 ${list.newCount} 条新话题")
            }
        }
    }
}

@Composable
private fun TopicRow(t: TopicDto, compact: Boolean, images: Boolean, onClick: () -> Unit) {
    val nc = LocalNodelocColors.current
    Surface(onClick = onClick, shape = RoundedCornerShape(if (compact) 10.dp else 18.dp),
        color = nc.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = if (compact) 10.dp else 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val author = t.author
                if (author != null) {
                    Avatar(author.username, SiteRepo.avatarUrl(author.avatarTemplate), if (compact) 20.dp else 26.dp)
                    Spacer(Modifier.width(7.dp))
                }
                Text(listOfNotNull(author?.username, t.nodeName).joinToString("  ·  "), Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
                    color = nc.onSurfaceVariant)
                if (t.isPinned) Icon(painterResource(R.drawable.ic_pin), "置顶",
                    Modifier.padding(end = 6.dp).size(14.dp), tint = nc.onSecondaryContainer)
                if (t.featured) Text("精选  ",
                    style = MaterialTheme.typography.labelSmall, color = nc.onSecondaryContainer)
                Text(SiteRepo.relativeTime(t.bumpedAt), style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
            }
            Row(Modifier.padding(top = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        color = nc.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (!compact && !t.excerpt.isNullOrBlank()) Text(t.excerpt, Modifier.padding(top = 5.dp),
                        style = MaterialTheme.typography.bodyMedium, color = nc.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!compact && images && !t.cover.isNullOrBlank()) AsyncImage(
                    model = absoluteUrl(t.cover, DiscourseApi.BASE), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.padding(start = 12.dp).size(76.dp).clip(RoundedCornerShape(12.dp)).background(nc.surfaceVariant))
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.tags.take(2).joinToString("  ") { "#${it.name}" }, Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = nc.onSecondaryContainer, style = MaterialTheme.typography.labelSmall)
                if (t.unreadCount > 0) Text("${t.unreadCount} 未读   ", style = MaterialTheme.typography.labelSmall, color = nc.onSecondaryContainer)
                Text(if (t.savedPostId != null) "已收藏" else "${t.likeCount} 票   ·   ${(t.postsCount - 1).coerceAtLeast(0)} 回复",
                    style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun OfficialTopBar(
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenNotificationTopic: (Long) -> Unit,
    onOpenChat: () -> Unit,
    checkinLoading: Boolean,
    checkinDone: Boolean,
    onCheckin: () -> Unit,
) {
    val nc = LocalNodelocColors.current
    val me = SessionRepo.currentUser.collectAsState().value
    var userMenuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).background(nc.headerBg).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onOpenDrawer) {
            Icon(Icons.Filled.Menu, contentDescription = "导航菜单", tint = nc.onSurfaceVariant)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Image(
                painter = painterResource(R.drawable.nodeloc_logo),
                contentDescription = "NodeLoc",
                modifier = Modifier.height(23.dp),
            )
        }
        if (me != null) {
            IconButton(onClick = onCheckin, enabled = !checkinLoading && !checkinDone) {
                if (checkinLoading) {
                    CircularProgressIndicator(color = nc.primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_calendar_heart),
                        contentDescription = if (checkinDone) "今日已签到" else "每日签到",
                        tint = if (checkinDone) nc.primary else nc.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        IconButton(onClick = onOpenSearch) {
            Icon(Icons.Filled.Search, contentDescription = "搜索", tint = nc.onSurfaceVariant)
        }
        if (me != null) {
            Spacer(Modifier.width(2.dp))
            Box {
                BadgedBox(
                    badge = {
                        if (me.unreadNotifications > 0) {
                            Badge {
                                Text(
                                    if (me.unreadNotifications > 99) "99+" else me.unreadNotifications.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    },
                ) {
                    Box(
                        modifier = Modifier.size(40.dp).clickable { userMenuOpen = !userMenuOpen },
                        contentAlignment = Alignment.Center,
                    ) {
                        Avatar(
                            name = me.username,
                            url = SiteRepo.avatarUrl(me.avatarTemplate, 48),
                            size = 32.dp,
                        )
                    }
                }
                UserNotificationsMenu(
                    expanded = userMenuOpen,
                    onDismissRequest = { userMenuOpen = false },
                    onViewAll = onOpenNotifications,
                    onOpenTopic = onOpenNotificationTopic,
                    onOpenChat = onOpenChat,
                )
            }
        } else {
            Spacer(Modifier.width(4.dp))
            Surface(
                onClick = onOpenLogin,
                shape = RoundedCornerShape(999.dp),
                color = nc.primary,
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("登录", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
