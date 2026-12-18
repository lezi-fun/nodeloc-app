package app.nodeloc.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import app.nodeloc.data.DiscourseApi
import app.nodeloc.data.SiteRepo
import app.nodeloc.data.v1.ApiChatMessage
import app.nodeloc.data.v1.ApiChatOverview
import app.nodeloc.ui.components.Avatar
import app.nodeloc.ui.components.CookedText
import app.nodeloc.ui.components.LoadingMark
import app.nodeloc.ui.theme.LocalNodelocColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class Room(val id: Int, val path: String, val title: String, val preview: String?, val unread: Int, val avatar: String? = null)

private fun ApiChatOverview.rooms(): List<Room> = buildList {
    directs.filter { it.with.isNotBlank() && '/' !in it.with }.forEach {
        add(Room(it.id, "messages/${it.with}", it.with, it.excerpt, it.unreadCount, it.avatar))
    }
    groups.forEach {
        add(Room(it.id, "chat/channels/${it.id}/messages", it.name ?: it.members.joinToString(), it.excerpt, it.unreadCount))
    }
    channels.sortedByDescending { it.joined }.forEach {
        add(Room(it.id, "chat/channels/${it.id}/messages", "# " + (it.name ?: it.slug.orEmpty()), it.excerpt, it.unreadCount))
    }
}.distinctBy { it.path }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(onBack: () -> Unit) {
    val nc = LocalNodelocColors.current
    var room by remember { mutableStateOf<Room?>(null) }
    var inbox by remember { mutableStateOf<List<Room>?>(null) }
    val revision by DiscourseApi.chatRevision.collectAsState()
    var retry by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    val inboxPosition = rememberLazyListState()
    val drafts = remember { mutableStateMapOf<String, String>() }
    fun back() { if (room != null) room = null else onBack() }
    BackHandler(room != null) { back() }
    LaunchedEffect(room, retry, revision) {
        if (room != null) return@LaunchedEffect
        failure = null
        try { inbox = DiscourseApi.chat().rooms() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { failure = e.message ?: "获取会话失败" }
    }
    Column(Modifier.fillMaxSize().background(nc.background).imePadding()) {
        TopAppBar(title = { Text(room?.title ?: "聊天", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            actions = { IconButton(onClick = { retry++ }) { Icon(Icons.Default.Refresh, "刷新") } })
        val active = room
        if (active == null) {
            failure?.let { TextButton(onClick = { retry++ }) { Text("$it · 重试") } }
            if (inbox == null && failure == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingMark() }
            if (inbox?.isEmpty() == true) Text("暂无会话，可在用户主页发起私信", Modifier.padding(20.dp))
            LazyColumn(state = inboxPosition) {
                items(inbox.orEmpty(), key = { it.path }) { item ->
                    Surface(onClick = { room = item }, color = nc.surface) {
                        ListItem(
                            headlineContent = { Text(item.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(item.preview.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Avatar(item.title, SiteRepo.avatarUrl(item.avatar), 42.dp) },
                            trailingContent = { if (item.unread > 0) Badge { Text(item.unread.toString()) } },
                        )
                    }
                }
            }
        } else key(active.path) {
            Conversation(active.id, active.path, retry, revision, drafts[active.path].orEmpty()) { drafts[active.path] = it }
        }
    }
}

@Composable
private fun ColumnScope.Conversation(roomId: Int, path: String, refresh: Int, revision: Int, draft: String, change: (String) -> Unit) {
    val nc = LocalNodelocColors.current
    val scope = rememberCoroutineScope()
    val position = rememberLazyListState()
    var messages by remember { mutableStateOf<List<ApiChatMessage>>(emptyList()) }
    var before by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var conversationId by remember { mutableIntStateOf(roomId) }
    var lastRead by remember { mutableIntStateOf(0) }
    suspend fun load(older: Boolean) {
        val cursor = if (older) before ?: return else null
        if (older) loading = true
        error = null
        try {
            val page = DiscourseApi.messages(path, cursor)
            conversationId = page.conversationId ?: conversationId
            lastRead = maxOf(lastRead, page.lastReadId ?: 0)
            if (older || !ready || messages.isEmpty()) before = page.nextBefore?.takeUnless { it == cursor }
            messages = (page.messages + messages).distinctBy { it.id }.sortedByDescending { it.id }
            ready = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "加载消息失败"
        } finally {
            if (older) loading = false
        }
    }
    LaunchedEffect(refresh, revision, retry) { load(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, conversationId) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                position.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int }.maxOrNull()
            }.collectLatest { visible ->
                if (visible == null || visible <= lastRead || conversationId <= 0) return@collectLatest
                delay(400)
                runCatching { DiscourseApi.markChatRead(conversationId, visible) }
                    .onSuccess { lastRead = maxOf(lastRead, visible) }
            }
        }
    }
    if (!ready && error == null) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingMark() }
    else LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true, state = position, contentPadding = PaddingValues(12.dp)) {
        if (ready && messages.isEmpty()) item { Text("还没有消息", color = nc.onSurfaceVariant) }
        items(messages, key = { it.id }) { message ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = if (message.fromMe) Alignment.End else Alignment.Start) {
                Text("${message.sender}  ·  ${SiteRepo.relativeTime(message.createdAt)}", color = nc.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                Surface(color = if (message.fromMe) nc.secondaryContainer else nc.surface, shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.padding(top = 4.dp).widthIn(max = 320.dp)) {
                    if (message.deleted) Text("消息已删除", Modifier.padding(12.dp))
                    else CookedText(message.html, Modifier.padding(12.dp))
                }
            }
        }
        if (before != null) item { TextButton(enabled = !loading, onClick = { scope.launch { load(true) } }) {
            Text(if (loading) "加载中…" else "更早的消息")
        } }
    }
    error?.let { TextButton(onClick = { retry++ }) { Text("$it · 刷新") } }
    Row(Modifier.fillMaxWidth().background(nc.surface).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(draft, change, modifier = Modifier.weight(1f), enabled = !sending, maxLines = 5,
            placeholder = { Text("发送消息") }, shape = RoundedCornerShape(20.dp))
        IconButton(enabled = !sending && ready && draft.isNotBlank(), onClick = {
            sending = true
            scope.launch {
                try {
                    val sent = DiscourseApi.sendMessage(path, draft.trim()).message
                    change("")
                    if (sent != null) messages = (listOf(sent) + messages).distinctBy { it.id }
                    retry++
                    position.animateScrollToItem(0)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "发送失败，请检查消息列表"
                } finally { sending = false }
            }
        }) {
            if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.AutoMirrored.Filled.Send, "发送")
        }
    }
}
