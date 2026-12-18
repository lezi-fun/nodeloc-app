package app.nodeloc.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nodeloc.data.ApiException
import app.nodeloc.data.DiscourseApi
import app.nodeloc.data.SiteRepo
import app.nodeloc.data.model.CategoryDto
import app.nodeloc.data.model.SearchPostDto
import app.nodeloc.data.model.SearchDto
import app.nodeloc.data.model.TopicDto
import app.nodeloc.ui.components.LoadingMark
import app.nodeloc.ui.theme.LocalNodelocColors
import app.nodeloc.util.hexColor
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Ready(val result: SearchDto) : SearchState
    data class Failed(val code: Int, val message: String) : SearchState
}

/** 筛选当前搜索结果，修改条件时无需重复请求。 */
@Serializable
data class AdvancedFilters(
    val searchType: String = "", // "" = 话题/帖子, "categories" = 节点/标签, "users" = 用户
    val categorySlug: String = "",
    val author: String = "",
    val minReplies: String = "",
    val order: String = "",
    val postsOnly: Boolean = false, // 类型下拉:话题/帖子
) {
    val isDefault: Boolean
        get() = this == AdvancedFilters()

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun encode(f: AdvancedFilters): String = json.encodeToString(AdvancedFilters.serializer(), f)
        fun decode(s: String): AdvancedFilters =
            if (s.isBlank()) AdvancedFilters()
            else runCatching { decodeFromString(s) }.getOrDefault(AdvancedFilters())

        private fun decodeFromString(s: String): AdvancedFilters = json.decodeFromString(s)
    }
}

@Composable
fun SearchScreen(onBack: () -> Unit, onOpenTopic: (TopicDto) -> Unit, onOpenProfile: (String) -> Unit, onNode: (CategoryDto) -> Unit) {
    val nc = LocalNodelocColors.current
    val focusRequester = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var advJson by rememberSaveable { mutableStateOf("") }
    var adv by remember { mutableStateOf(AdvancedFilters.decode(advJson)) }
    // 每次进入搜索页自动折叠(不跨页面保留展开状态)
    var advOpen by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf<SearchState>(SearchState.Idle) }
    var catMap by remember { mutableStateOf<Map<Int, CategoryDto>>(emptyMap()) }

    fun updateFilters(f: AdvancedFilters) {
        adv = f
        advJson = AdvancedFilters.encode(f)
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        catMap = SiteRepo.categories()
    }

    LaunchedEffect(query.trim()) {
        val term = query.trim()
        if (term.isEmpty()) {
            state = SearchState.Idle
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(350)
        state = SearchState.Loading
        state = try {
            SearchState.Ready(DiscourseApi.search(term))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            SearchState.Failed(e.code, e.message ?: "网络错误")
        } catch (e: Exception) {
            SearchState.Failed(0, e.message ?: "网络错误")
        }
    }

    val filtered = remember(state, adv, catMap) {
        val result = (state as? SearchState.Ready)?.result
        if (result == null || adv.isDefault || adv.searchType.isNotBlank()) state
        else {
            val matches = result.topics.filter { topic ->
                (adv.categorySlug.isBlank() || catMap[topic.categoryId]?.slug == adv.categorySlug) &&
                    (adv.author.isBlank() || topic.author?.username.equals(adv.author.trim().removePrefix("@"), true)) &&
                    (topic.postsCount - 1 >= (adv.minReplies.toIntOrNull() ?: 0))
            }
            val sorted = when (adv.order) {
                "latest", "latest_topic" -> matches.sortedByDescending { it.bumpedAt }
                "replies" -> matches.sortedByDescending { it.postsCount }
                else -> matches
            }
            SearchState.Ready(result.copy(topics = sorted))
        }
    }

    Column(Modifier.fillMaxSize().background(nc.background)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).background(nc.headerBg).padding(start = 4.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = nc.onBackground)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("搜索话题…", color = nc.onSurfaceVariant) },
                shape = RoundedCornerShape(21.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = nc.outlineVariant,
                    focusedBorderColor = nc.primary,
                    cursorColor = nc.primary,
                ),
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = { query = "" }) {
                    Icon(Icons.Filled.Close, "清空", tint = nc.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = nc.outlineVariant)

        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp)) {
            // 搜索类型:话题/帖子、节点/标签、用户
            DropdownField(
                header = "话题/帖子",
                options = listOf(
                    "" to "话题",
                    "posts" to "帖子",
                    "categories" to "节点",
                    "users" to "用户",
                ),
                selectedValue = adv.searchType,
                onSelect = { v -> updateFilters(AdvancedFilters(searchType = v ?: "", postsOnly = v == "posts")); advOpen = false },
            )
            Spacer(Modifier.height(8.dp))
            if (adv.searchType.isBlank()) {
            Surface(
                onClick = { advOpen = !advOpen },
                shape = RoundedCornerShape(21.dp),
                color = Color.Transparent,
                border = androidx.compose.foundation.BorderStroke(1.dp, nc.outlineVariant),
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) {
                Row(
                    Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        if (adv.isDefault) "筛选当前结果" else "筛选当前结果 · 已启用",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (adv.isDefault) nc.onBackground else nc.primary,
                    )
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = nc.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            AnimatedVisibility(visible = advOpen) {
                AdvancedPanel(
                    filters = adv,
                    categories = catMap.values.sortedBy { it.position },
                    onChange = ::updateFilters,
                )
            }
            }
        }

        when (val s = filtered) {
            SearchState.Idle -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text("输入关键词开始搜索", color = nc.onSurfaceVariant)
            }
            SearchState.Loading -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) { LoadingMark() }
            is SearchState.Failed -> Box(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        if (s.code == 403) Icons.Filled.Lock else Icons.Filled.Warning,
                        contentDescription = null,
                        tint = nc.onSurfaceVariant,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (s.code == 403) "无权搜索该内容" else s.message,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = nc.onBackground,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            is SearchState.Ready -> {
                val hasResults = when (adv.searchType) {
                    "users" -> s.result.users.isNotEmpty()
                    "categories" -> s.result.categories.isNotEmpty()
                    else -> if (adv.postsOnly) s.result.posts.isNotEmpty() else s.result.topics.isNotEmpty()
                }
                if (!hasResults) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val emptyText = when (adv.searchType) {
                            "users" -> "没有找到相关用户"
                            "categories" -> "没有找到相关节点"
                            else -> "没有找到相关话题"
                        }
                        Text(emptyText, color = nc.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        // 只在话题/帖子搜索时显示排序选项
                        if (adv.searchType.isBlank()) {
                            item(key = "order") {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Spacer(Modifier.weight(1f))
                                    Text("排序依据", style = MaterialTheme.typography.labelMedium, color = nc.onSurfaceVariant)
                                    Spacer(Modifier.width(6.dp))
                                    DropdownField(
                                        header = "相关度",
                                        options = listOf(
                                            "" to "相关度",
                                            "latest" to "最新发帖",
                                            "replies" to "最多回复",
                                        ),
                                        selectedValue = adv.order,
                                        onSelect = { v -> updateFilters(adv.copy(order = v ?: "")) },
                                        compact = true,
                                    )
                                }
                            }
                        }
                        when (adv.searchType) {
                            "users" -> {
                                items(s.result.users, key = { "u${it.username}" }) { user ->
                                    UserResultRow(user = user, onOpenProfile = onOpenProfile)
                                    HorizontalDivider(color = nc.outlineVariant)
                                }
                            }
                            "categories" -> {
                                items(s.result.categories, key = { "c${it.id}" }) { category ->
                                    CategoryResultRow(category = category, onClick = { onNode(category) })
                                    HorizontalDivider(color = nc.outlineVariant)
                                }
                            }
                            else -> {
                                if (adv.postsOnly) {
                                    // 帖子模式:逐条列出匹配的帖子
                                    items(s.result.posts, key = { "p${it.id}" }) { post ->
                                        PostResultRow(
                                            post = post,
                                            topicTitle = s.result.topics.firstOrNull { it.id == post.topicId }?.title.orEmpty(),
                                            onClick = {
                                                onOpenTopic(s.result.topics.firstOrNull { it.id == post.topicId } ?: TopicDto(post.topicId, ""))
                                            },
                                        )
                                        HorizontalDivider(color = nc.outlineVariant)
                                    }
                                } else {
                                    items(s.result.topics, key = { it.id }) { topic ->
                                        SearchResultRow(
                                            topic = topic,
                                            blurb = s.result.posts.associateBy { it.topicId }[topic.id],
                                            category = catMap[topic.categoryId]
                                                ?: s.result.categories.firstOrNull { it.id == topic.categoryId },
                                            onClick = { onOpenTopic(topic) },
                                        )
                                        HorizontalDivider(color = nc.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 筛选本次返回的话题，避免将旧版搜索语法拼进关键词。 */
@Composable
private fun AdvancedPanel(
    filters: AdvancedFilters,
    categories: List<CategoryDto>,
    onChange: (AdvancedFilters) -> Unit,
) {
    val nc = LocalNodelocColors.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DropdownField(
            header = "所有节点",
            options = listOf("" to "所有节点") + categories.map { (it.slug.ifBlank { it.id.toString() }) to it.name },
            selectedValue = filters.categorySlug,
            onSelect = { v -> onChange(filters.copy(categorySlug = v ?: "")) },
        )
        OutlinedTextField(
            value = filters.author,
            onValueChange = { onChange(filters.copy(author = it)) },
            singleLine = true,
            placeholder = { Text("发帖人用户名", color = nc.onSurfaceVariant) },
            shape = RoundedCornerShape(21.dp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = filters.minReplies,
                onValueChange = { v -> onChange(filters.copy(minReplies = v.filter(Char::isDigit).take(5))) },
                singleLine = true,
                placeholder = { Text("最少回复", color = nc.onSurfaceVariant) },
                shape = RoundedCornerShape(21.dp),
                colors = fieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = LocalNodelocColors.current.outlineVariant,
    focusedBorderColor = LocalNodelocColors.current.primary,
    cursorColor = LocalNodelocColors.current.primary,
)

/** 官网风格下拉选择框 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(
    header: String,
    options: List<Pair<String, String>>,
    selectedValue: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val nc = LocalNodelocColors.current
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selectedValue }?.second?.ifBlank { null } ?: header,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            shape = RoundedCornerShape(21.dp),
            colors = fieldColors(),
            textStyle = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .let { if (compact) it.height(48.dp) else it.fillMaxWidth() },
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label, fontWeight = if (value == selectedValue) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        onSelect(value.ifBlank { null })
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchResultRow(topic: TopicDto, blurb: SearchPostDto?, category: CategoryDto?, onClick: () -> Unit) {
    val nc = LocalNodelocColors.current
    Surface(onClick = onClick, color = nc.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                topic.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Normal,
                color = nc.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            blurb?.blurb?.takeIf { it.isNotBlank() }?.let { text ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = nc.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                category?.let { cat ->
                    Box(Modifier.size(8.dp).background(hexColor(cat.color), CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        cat.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = nc.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(9.dp))
                }
                Text(
                    (topic.postsCount - 1).coerceAtLeast(0).toString() + " 回复",
                    style = MaterialTheme.typography.labelSmall,
                    color = nc.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(SiteRepo.relativeTime(topic.bumpedAt), style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
            }
        }
    }
}

/** 帖子模式结果行:作者 + 所属话题标题 + 匹配片段 */
@Composable
private fun PostResultRow(post: SearchPostDto, topicTitle: String, onClick: () -> Unit) {
    val nc = LocalNodelocColors.current
    Surface(onClick = onClick, color = nc.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            if (topicTitle.isNotBlank()) {
                Text(
                    topicTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Normal,
                    color = nc.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                post.blurb,
                style = MaterialTheme.typography.bodySmall,
                color = nc.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    post.username,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = nc.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(SiteRepo.relativeTime(post.createdAt), style = MaterialTheme.typography.labelSmall, color = nc.onSurfaceVariant)
            }
        }
    }
}

/** 用户搜索结果行 */
@Composable
private fun UserResultRow(user: app.nodeloc.data.model.UserDto, onOpenProfile: (String) -> Unit) {
    val nc = LocalNodelocColors.current
    Surface(onClick = { onOpenProfile(user.username) }, color = nc.surface, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            app.nodeloc.ui.components.Avatar(
                user.username,
                app.nodeloc.data.SiteRepo.avatarUrl(user.avatarTemplate),
                48.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    user.username,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = nc.onBackground,
                )
            }
        }
    }
}

/** 分类/节点搜索结果行 */
@Composable
private fun CategoryResultRow(category: CategoryDto, onClick: () -> Unit) {
    val nc = LocalNodelocColors.current
    Surface(onClick = onClick, color = nc.surface, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).background(hexColor(category.color), CircleShape))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    category.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = nc.onBackground,
                )
            }
        }
    }
}
