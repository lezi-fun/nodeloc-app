package app.nodeloc.data

import android.content.Context
import android.net.Uri
import app.nodeloc.data.model.CurrentUserDto
import app.nodeloc.data.v1.ApiUserEnvelope
import app.nodeloc.data.v1.current
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object SessionRepo {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val _currentUser = MutableStateFlow<CurrentUserDto?>(null)
    val currentUser = _currentUser.asStateFlow()

    fun init(context: Context) {
        SessionStore.init(context)
        if (SessionStore.token != null) SessionStore.cachedUserJson()?.let {
            _currentUser.value = runCatching { json.decodeFromString<CurrentUserDto>(it) }.getOrNull()
        }
    }

    @Synchronized fun reject(bearer: String) {
        if (bearer != SessionStore.token) return
        SessionStore.clear()
        SiteRepo.invalidate()
        _currentUser.value = null
    }

    suspend fun refresh() {
        val token = SessionStore.token ?: return
        val user = runCatching { DiscourseApi.currentUser() }.getOrNull() ?: return
        synchronized(this) {
            if (token == SessionStore.token) {
                SessionStore.cacheUser(json.encodeToString(user))
                _currentUser.value = user
            }
        }
    }

    private suspend fun adopt(result: ApiUserEnvelope) = withContext(Dispatchers.IO) {
        val bearer = result.token?.takeIf { it.isNotBlank() && result.user.id > 0 && result.user.username.isNotBlank() }
            ?: throw ApiException(0, message = "未能建立登录会话，请重试")
        val user = result.user.current(0)
        synchronized(this@SessionRepo) {
            SessionStore.save(bearer, json.encodeToString(user))
            SiteRepo.invalidate()
            _currentUser.value = user
        }
    }

    suspend fun login(login: String, password: String, totp: String?, captcha: String?) {
        adopt(DiscourseApi.login(login, password, totp, captcha))
    }

    fun authorizationUrl(url: String): Uri {
        val start = Uri.parse(url)
        require(start.scheme == "https" && start.host == "www.nodeloc.com" && start.port == -1 && start.userInfo == null)
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val secret = encoder.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
        SessionStore.startLogin(secret)
        val challenge = encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(secret.toByteArray()))
        return start.buildUpon().appendQueryParameter("app", "android")
            .appendQueryParameter("redirect_uri", "nodeloc://auth")
            .appendQueryParameter("code_challenge", challenge).build()
    }

    suspend fun completeLogin(uri: Uri) {
        if (uri.scheme != "nodeloc" || uri.authority != "auth" || SessionStore.token != null) return
        val verifier = SessionStore.takeVerifier() ?: return
        val code = uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
            ?: throw ApiException(0, message = "已取消登录")
        adopt(DiscourseApi.exchange(code, verifier))
    }

    suspend fun logout() {
        val token = SessionStore.token ?: return
        reject(token)
        runCatching { DiscourseApi.logout(token) }
    }
}
