package app.nodeloc

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import app.nodeloc.data.SessionRepo
import androidx.compose.runtime.mutableStateOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.nodeloc.data.NotificationSync
import app.nodeloc.ui.AppRoot
import app.nodeloc.ui.theme.NodelocTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val openNotifications = mutableStateOf(false)
    private val notificationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openNotifications.value = intent.getBooleanExtra("open_notifications", false)
        if (savedInstanceState == null) handleLogin(intent)
        setContent {
            NodelocTheme {
                AppRoot(
                    openNotifications = openNotifications.value,
                    onNotificationsOpened = { openNotifications.value = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLogin(intent)
        if (intent.getBooleanExtra("open_notifications", false)) {
            openNotifications.value = true
        }
    }

    private fun handleLogin(intent: android.content.Intent) {
        val uri = intent.data ?: return
        if (uri.scheme != "nodeloc" || uri.authority != "auth") return
        intent.data = null
        lifecycleScope.launch {
            runCatching { SessionRepo.completeLogin(uri) }.onFailure {
                android.widget.Toast.makeText(this@MainActivity, it.message ?: "登录失败", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        notificationScope.launch {
            NotificationSync.check(this@MainActivity)
        }
    }

    override fun onDestroy() {
        notificationScope.cancel()
        super.onDestroy()
    }
}
