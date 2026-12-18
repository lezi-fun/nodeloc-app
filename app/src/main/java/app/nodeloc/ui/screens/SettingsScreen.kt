package app.nodeloc.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.nodeloc.BuildConfig
import app.nodeloc.data.SessionRepo
import app.nodeloc.ui.theme.LocalNodelocColors

class ReadingPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("reading", Context.MODE_PRIVATE)
    var compact by mutableStateOf(prefs.getBoolean("compact", false))
        private set
    var images by mutableStateOf(prefs.getBoolean("images", true))
        private set
    fun compact(value: Boolean) {
        compact = value
        prefs.edit().putBoolean("compact", value).apply()
    }
    fun images(value: Boolean) {
        images = value
        prefs.edit().putBoolean("images", value).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(prefs: ReadingPreferences, onBack: () -> Unit, onLogout: () -> Unit) {
    val nc = LocalNodelocColors.current
    val me by SessionRepo.currentUser.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(nc.background)) {
        TopAppBar(title = { Text("设置") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("首页阅读", color = nc.onSecondaryContainer, style = MaterialTheme.typography.titleSmall)
            Surface(shape = MaterialTheme.shapes.large, color = nc.surface) {
                Column {
                    ReadingSwitch("紧凑模式", "隐藏摘要和缩略图，减小话题间距", prefs.compact, prefs::compact)
                    if (!prefs.compact) ReadingSwitch("显示缩略图", "关闭后可节省移动数据", prefs.images, prefs::images)
                }
            }
            Text("NodeLoc 社区版  ${BuildConfig.VERSION_NAME}", color = nc.onSurfaceVariant)
            if (me != null) OutlinedButton(onClick = { confirm = true }) { Text("退出 @${me?.username}") }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("退出当前账号？") },
        confirmButton = { TextButton(onClick = { confirm = false; onLogout() }) { Text("退出") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}

@Composable
private fun ReadingSwitch(title: String, description: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = value, role = Role.Switch, onValueChange = change).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall, color = LocalNodelocColors.current.onSurfaceVariant)
        }
        Switch(checked = value, onCheckedChange = null)
    }
}
