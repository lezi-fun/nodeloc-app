package app.nodeloc.data

import app.nodeloc.BuildConfig
import app.nodeloc.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Klipy is external. Do not share the site transport, cookies or headers. */
object GifSearch {
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    val configured get() = BuildConfig.KLIPY_KEY.isNotEmpty()

    suspend fun find(term: String): List<GifResultDto> = withContext(Dispatchers.IO) {
        val url = "https://api.klipy.com/v2/search".toHttpUrl().newBuilder()
            .addQueryParameter("key", BuildConfig.KLIPY_KEY)
            .addQueryParameter("media_filter", "gif").addQueryParameter("limit", "24")
            .addQueryParameter("q", term).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw ApiException(response.code, message = "暂时无法搜索 GIF")
            val raw = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
            (raw["results"] as? JsonArray).orEmpty().mapNotNull { element ->
                val item = element.jsonObject
                val gif = item["media_formats"]?.jsonObject?.get("gif")?.jsonObject ?: return@mapNotNull null
                val src = gif["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("https://") }
                    ?: return@mapNotNull null
                val dims = gif["dims"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.intOrNull }
                GifResultDto(item["id"]?.jsonPrimitive?.content ?: src, item["title"]?.jsonPrimitive?.content.orEmpty(),
                    GifMediaFormatsDto(GifMediaDto(src, dims)))
            }.distinctBy { it.id }
        }
    }
}
