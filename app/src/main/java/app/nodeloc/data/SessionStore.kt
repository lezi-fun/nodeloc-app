package app.nodeloc.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The 1.x Discourse cookie is not a v1 bearer token. Keep account state in
 * its own file and encrypt both the session and the short-lived PKCE secret. */
object SessionStore {
    private const val ALIAS = "app.nodeloc.session.v1"
    private lateinit var prefs: SharedPreferences
    @Volatile var token: String? = null
        private set

    @Synchronized fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("native_session", Context.MODE_PRIVATE)
        context.getSharedPreferences("nodeloc_session", Context.MODE_PRIVATE).edit().clear().apply()
        token = read("bearer")
        if (token == null) prefs.edit().remove("user").apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun encrypt(name: String, value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name.toByteArray())
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()))
    }

    private fun read(name: String): String? = runCatching {
        val value = Base64.getDecoder().decode(prefs.getString(name, null) ?: return null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, value, 0, 12))
        cipher.updateAAD(name.toByteArray())
        cipher.doFinal(value, 12, value.size - 12).decodeToString()
    }.getOrNull()

    @Synchronized fun startLogin(secret: String) {
        prefs.edit().putString("pkce", encrypt("pkce", secret)).putLong("started", System.currentTimeMillis()).apply()
    }

    @Synchronized fun takeVerifier(): String? {
        val age = System.currentTimeMillis() - prefs.getLong("started", 0)
        val value = read("pkce")
        prefs.edit().remove("pkce").remove("started").apply()
        return value?.takeIf { age in 0..900_000L }
    }

    @Synchronized fun save(bearer: String, user: String) {
        prefs.edit().clear().putString("bearer", encrypt("bearer", bearer)).putString("user", user).apply()
        token = bearer
    }

    fun cachedUserJson(): String? = prefs.getString("user", null)
    fun cacheUser(json: String) = prefs.edit().putString("user", json).apply()
    fun markCheckedIn(userId: Int, date: String) = prefs.edit().putString("checkin_$userId", date).apply()
    fun isCheckedIn(userId: Int, date: String) = prefs.getString("checkin_$userId", null) == date
    fun lastNotifiedNotificationId(): Long = prefs.getLong("lastNotification", -1L)
    fun markNotificationNotified(id: Long) = prefs.edit().putLong("lastNotification", id).apply()

    @Synchronized fun clear() {
        token = null
        prefs.edit().clear().apply()
    }
}
