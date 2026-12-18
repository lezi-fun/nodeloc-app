package app.nodeloc.data.v1

import app.nodeloc.BuildConfig
import app.nodeloc.data.ApiException
import app.nodeloc.data.httpError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalSerializationApi::class)
internal val wireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    namingStrategy = JsonNamingStrategy.SnakeCase
}

internal inline fun <reified T> decode(body: String): T = try {
    wireJson.decodeFromString<T>(body)
} catch (e: SerializationException) {
    throw ApiException(0, message = "服务器返回的数据不完整，请稍后重试")
}

/** Only site API requests go through this client. A late 401 belongs to the
 * credential attached when the call started, never a newly signed-in account. */
internal class Transport(
    private val token: () -> String?,
    private val rejected: (String) -> Unit,
    base: String = "https://www.nodeloc.com",
) {
    private val root = "$base/api/v1/".toHttpUrl()
    private val reads = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
    private val writes = reads.newBuilder()
        .retryOnConnectionFailure(false)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    private val events = reads.newBuilder().callTimeout(0, TimeUnit.SECONDS)
        .readTimeout(70, TimeUnit.SECONDS).dispatcher(Dispatcher()).build()

    suspend fun listen(onEvent: (String) -> Unit) = suspendCancellableCoroutine<Unit> { cont ->
        val request = request("notifications/stream").newBuilder().header("Accept", "text/event-stream").build()
        val call = events.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resume(Unit) }
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) return@use
                        onEvent("connected")
                        val source = it.body?.source() ?: return@use
                        var event = ""
                        while (cont.isActive) {
                            val line = source.readUtf8Line() ?: break
                            if (line.startsWith("event:")) event = line.substringAfter(':').trim()
                            if (line.isEmpty()) {
                                if (event == "chat" || event == "unread") onEvent(event)
                                event = ""
                            }
                        }
                    }
                } catch (_: IOException) {
                    // Reconnect with backoff while the app remains in the foreground.
                } finally { if (cont.isActive) cont.resume(Unit) }
            }
        })
    }

    fun request(
        path: String,
        query: Map<String, String> = emptyMap(),
        method: String = "GET",
        body: RequestBody? = null,
        bearer: String? = token(),
        key: String? = null,
    ): Request {
        val url = root.newBuilder().apply {
            path.split('/').forEach {
                require(it.isNotBlank() && it != "." && it != "..")
                addPathSegment(it)
            }
            query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()
        return Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Accept-Language", "zh-CN")
            .header("User-Agent", "NodeLoc-Community/${BuildConfig.VERSION_NAME} (Android)")
            .apply {
                bearer?.let { header("Authorization", "Bearer $it") }
                key?.let { header("Idempotency-Key", it) }
            }.method(method, body).build()
    }

    suspend fun execute(request: Request): String = suspendCancellableCoroutine { cont ->
        val call = (if (request.method == "GET") reads else writes).newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(ApiException(0, message = "网络连接失败，请检查网络后重试"))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val text = it.body?.string().orEmpty()
                        if (!it.isSuccessful) {
                            if (it.code == 401) request.header("Authorization")?.removePrefix("Bearer ")?.let(rejected)
                            throw httpError(it.code, text)
                        }
                        cont.resume(text)
                    }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        })
    }

    suspend inline fun <reified T> get(path: String, query: Map<String, String> = emptyMap()): T =
        withContext(Dispatchers.Default) { decode(execute(request(path, query))) }

    suspend fun send(
        method: String,
        path: String,
        json: JsonObject = JsonObject(emptyMap()),
        bearer: String? = token(),
        key: String? = null,
    ): String {
        val payload = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        return execute(request(path, method = method, body = payload, bearer = bearer, key = key))
    }
}
