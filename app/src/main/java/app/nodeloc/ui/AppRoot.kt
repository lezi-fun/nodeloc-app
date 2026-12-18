package app.nodeloc.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import app.nodeloc.BuildConfig
import app.nodeloc.data.*
import app.nodeloc.data.model.CategoryDto
import app.nodeloc.data.model.TopicDto
import app.nodeloc.data.v1.*
import app.nodeloc.ui.components.AppUpdateDialog
import app.nodeloc.ui.components.NodeLocDrawer
import app.nodeloc.ui.screens.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
fun AppRoot(
    openNotifications: Boolean = false,
    onNotificationsOpened: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me by SessionRepo.currentUser.collectAsState()
    val home = remember(me?.id) { HomeState() }
    val prefs = remember { ReadingPreferences(context.applicationContext) }
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val holder = rememberSaveableStateHolder()
    fun push(page: String) {
        if (stack.last() != page) stack = stack + page
    }
    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }
    fun topic(id: Long) = push("topic/" + DetailArgs(id, "", 0, false).toJson())
    fun node(category: CategoryDto) {
        home.filter(node = category.slug, label = category.name)
        stack = listOf("home")
    }
    fun chat() = push(if (me == null) "login" else "chat")

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { AppUpdateManager.checkForUpdates(BuildConfig.VERSION_NAME, scope) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, me?.id) {
        if (me != null) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { DiscourseApi.listen() }
    }
    LaunchedEffect(me?.id) {
        if (me == null) {
            if (stack.any { it == "chat" || it == "notifications" || it == "create" }) stack = listOf("home", "login")
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            SessionRepo.refresh()
        }
    }
    LaunchedEffect(openNotifications) {
        if (openNotifications) {
            push(if (me != null) "notifications" else "login")
            onNotificationsOpened()
        }
    }
    BackHandler(drawer.isOpen || stack.size > 1 || home.filterName.isNotEmpty()) {
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            stack.size > 1 -> pop()
            else -> { home.filterName = ""; home.selected = FeedQuery(Feed.Recommended) }
        }
    }
    ModalNavigationDrawer(
        drawerState = drawer, gesturesEnabled = drawer.isOpen,
        drawerContent = {
            NodeLocDrawer(
                onClose = { scope.launch { drawer.close() } },
                onOpenLogin = { push("login") },
                onOpenTopicId = ::topic,
                onOpenProfile = { push("user/$it") },
                onOpenSettings = { push("settings") },
                onOpenChat = ::chat,
                onNode = ::node,
                onTag = { home.filter(tag = it, label = "#$it") },
                onHome = { home.filterName = ""; home.selected = FeedQuery(Feed.Recommended) },
            )
        },
    ) {
        AnimatedContent(targetState = stack.lastIndex to stack.last(), modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val step = if (targetState.first > initialState.first) 1 else -1
                (fadeIn(tween(185)) + slideInHorizontally(tween(240)) { step * it / 8 }) togetherWith
                    (fadeOut(tween(125)) + slideOutHorizontally(tween(185)) { -step * it / 14 })
            }, label = "navigation") { (index, route) ->
            val key = "$index/$route"
            val latestStack by rememberUpdatedState(stack)
            DisposableEffect(key) {
                onDispose { if (latestStack.getOrNull(index) != route) holder.removeState(key) }
            }
            holder.SaveableStateProvider(key) {
                val back: () -> Unit = { if (stack.last() == route) pop() }
                when (route.substringBefore('/')) {
                    "notifications" -> NotificationsScreen(back, ::topic, ::chat)
                    "settings" -> SettingsScreen(prefs, back) {
                        stack = listOf("home")
                        scope.launch { SessionRepo.logout() }
                    }
                    "user" -> UserProfileScreen(route.substringAfter('/'), back, ::topic)
                    "topic" -> TopicDetailScreen(DetailArgs.fromJson(route.substringAfter('/')), back,
                        onOpenLogin = { push("login") }, onOpenProfile = { push("user/$it") })
                    "search" -> SearchScreen(back, { push("topic/" + DetailArgs.of(it).toJson()) }, { push("user/$it") }, ::node)
                    "login" -> LoginScreen(back)
                    "chat" -> ChatScreen(back)
                    "create" -> CreateTopicScreen(back) { id -> pop(); topic(id) }
                    else -> TopicListScreen(
                        home, prefs.compact, prefs.images,
                        onOpenDrawer = { scope.launch { drawer.open() } },
                        onOpenSearch = { push("search") },
                        onOpenTopic = { push("topic/" + DetailArgs.of(it).toJson()) },
                        onOpenLogin = { push("login") },
                        onOpenCreateTopic = { push("create") },
                        onOpenNotifications = { push("notifications") },
                        onOpenNotificationTopic = ::topic, onOpenChat = ::chat,
                    )
                }
            }
        }
    }

    // 应用更新对话框
    if (AppUpdateManager.showUpdateDialog) {
        val context = androidx.compose.ui.platform.LocalContext.current
        AppUpdateDialog(
            onDismiss = {
                AppUpdateManager.dismissDialog()
            },
            onUpdate = {
                AppUpdateManager.dismissDialog()
                // 下载并安装 APK
                app.nodeloc.data.ApkDownloadManager.downloadAndInstall(
                    context = context,
                    downloadUrl = AppUpdateManager.apkDownloadUrl,
                    version = AppUpdateManager.newVersion
                )
            },
            message = AppUpdateManager.updateMessage,
        )
    }
}

data class DetailArgs(val id: Long, val title: String, val categoryId: Int, val pinned: Boolean) {
    fun toJson(): String =
        """{"id":$id,"title":${JsonPrimitive(title)},"categoryId":$categoryId,"pinned":$pinned}"""

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun of(t: TopicDto) = DetailArgs(t.id, t.title, t.categoryId, t.isPinned)
        fun fromJson(s: String): DetailArgs {
            val o: JsonObject = json.parseToJsonElement(s).jsonObject
            return DetailArgs(
                id = o["id"]!!.jsonPrimitive.content.toLong(),
                title = o["title"]?.jsonPrimitive?.content ?: "",
                categoryId = o["categoryId"]?.jsonPrimitive?.content?.toInt() ?: 0,
                pinned = o["pinned"]?.jsonPrimitive?.content == "true",
            )
        }
    }
}
