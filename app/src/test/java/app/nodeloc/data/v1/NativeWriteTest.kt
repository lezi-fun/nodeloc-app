package app.nodeloc.data.v1

import app.nodeloc.data.ApiException
import app.nodeloc.data.SecondFactorRequiredException
import app.nodeloc.data.SiteClient
import okhttp3.mockwebserver.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue

/** Only loopback receives writes. Inspect exactly what crossed the HTTP boundary. */
class NativeWriteTest {
    private data class Write(val path: String, val auth: String?, val key: String?, val body: JsonObject)
    private val requests = LinkedBlockingQueue<Write>()
    private val rejected = LinkedBlockingQueue<String>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val raw = request.body.readUtf8().ifBlank { "{}" }
                val body = Json.parseToJsonElement(raw).jsonObject
                val route = request.method + " " + request.path.orEmpty().removePrefix("/api/v1/")
                requests.add(Write(route, request.getHeader("Authorization"), request.getHeader("Idempotency-Key"), body))
                val (status, response) = when (route) {
                    "POST auth/login" -> if (body["code"] == null)
                        401 to """{"error":{"code":"second_factor_required","message":"2FA"}}"""
                        else 200 to """{"user":{"id":4,"username":"test"},"token":"new"}"""
                    "POST auth/app/exchange" -> 200 to """{"user":{"id":4,"username":"test"},"token":"new"}"""
                    "POST topics" -> 201 to """{"topic":{"id":123},"post":{"id":456}}"""
                    "POST topics/123/posts" -> 201 to """{"post":{"id":457,"post_number":8}}"""
                    "PUT posts/456/vote" -> 200 to """{"upvotes":8,"downvotes":3,"viewer_vote":-1}"""
                    "PUT polls/1/votes" -> 200 to """{"poll":{"id":1,"voted":true}}"""
                    "POST checkin" -> 200 to """{"points":8,"day":"2026-12-18"}"""
                    "POST notifications/read" -> 401 to """{"error":{"code":"unauthorized"}}"""
                    else -> 200 to "{}"
                }
                return MockResponse().setResponseCode(status).setBody(response)
            }
        }
        start()
    }
    private val client = SiteClient(Transport({ "session" }, { rejected.add(it) }, server.url("/").toString().trimEnd('/')))
    @After fun stop() { server.shutdown() }

    @Test fun topicFollowUsesNotificationLevels() = runBlocking {
        client.setTopicFollowing(27, true)
        client.setTopicFollowing(27, false)
        val watch = requests.remove()
        assertEquals("PUT topics/27/follow", watch.path)
        assertEquals(JsonPrimitive("watching"), watch.body["level"])
        assertEquals(JsonPrimitive("normal"), requests.remove().body["level"])
    }

    @Test fun onlyAVisibleConversationAdvancesReadPosition() = runBlocking {
        client.messages("messages/test", 240)
        assertEquals("GET messages/test?limit=50&read=0&before=240", requests.remove().path)
        client.markChatRead(16, 243)
        val seen = requests.remove()
        assertEquals("PUT chat/conversations/16/read", seen.path)
        assertEquals(JsonPrimitive(243), seen.body["message_id"])
        client.postTopicTimings(123, mapOf(1 to 100L, 32 to 850L, 4 to 600L), 1550L, "reader")
        val topic = requests.remove()
        assertEquals("PUT topics/123/read", topic.path)
        assertEquals("Bearer reader", topic.auth)
        assertEquals(JsonPrimitive(32), topic.body["post_number"])
    }

    @Test fun passwordAndPkceNeverCarryExistingSession() = runBlocking {
        try {
            client.login("test", "sample", null, "challenge")
            fail("second factor expected")
        } catch (_: SecondFactorRequiredException) { }
        val first = requests.remove()
        assertNull(first.auth)
        assertEquals("challenge", first.body["captcha"]!!.jsonPrimitive.content)
        assertEquals("new", client.login("test", "sample", "123456", null).token)
        val second = requests.remove()
        assertEquals("123456", second.body["code"]!!.jsonPrimitive.content)
        assertFalse(second.body.containsKey("captcha"))
        client.exchange("code", "verifier")
        val exchange = requests.remove()
        assertEquals("POST auth/app/exchange", exchange.path)
        assertEquals("verifier", exchange.body["code_verifier"]!!.jsonPrimitive.content)
        assertNull(exchange.auth)
        assertTrue(rejected.isEmpty())
    }

    @Test fun postAndReplyCarryNodeTagsAndReplyNumber() = runBlocking {
        val topic = client.createTopic("你好", "测试", "vps", listOf("VPS", "教程"))
        assertEquals(123, topic.topic?.id)
        val first = requests.remove()
        assertEquals("POST topics", first.path)
        assertEquals("Bearer session", first.auth)
        assertEquals("vps", first.body["node"]!!.jsonPrimitive.content)
        assertEquals(2, first.body["tags"]!!.jsonArray.size)
        val reply = client.createPost(123, "reply", 7)
        assertEquals(8, reply.post?.postNumber)
        assertEquals(7, requests.remove().body["reply_to_post_number"]!!.jsonPrimitive.int)
    }

    @Test fun bookmarkAndVotesUsePostIdAndNumericPayloads() = runBlocking {
        assertEquals(456L, client.bookmarkPost(456))
        client.deleteBookmark(456)
        assertEquals("PUT posts/456/bookmark", requests.remove().path)
        assertEquals("DELETE posts/456/bookmark", requests.remove().path)
        assertEquals(-1, client.votePost(456, "down", false).viewerVote)
        assertEquals(JsonPrimitive(-1), requests.remove().body["value"])
        client.votePost(456, "down", true)
        assertEquals(JsonPrimitive(0), requests.remove().body["value"])
        assertTrue(client.votePoll(1, setOf(3, 5)).voted)
        assertEquals("[3,5]", requests.remove().body["option_ids"].toString())
    }

    @Test fun purchaseAndCheckinAreNotReplayed() = runBlocking {
        client.lotteryParticipate(67, 4, true, "purchase-id")
        val call = requests.remove()
        assertEquals("POST lotteries/67/tickets", call.path)
        assertEquals("purchase-id", call.key)
        assertEquals(JsonPrimitive(0), call.body["tickets"])
        assertEquals(8, client.checkIn().points)
        assertEquals("POST checkin", requests.remove().path)
        assertTrue(requests.isEmpty())
    }

    @Test fun rejectionCarriesTheCredentialActuallySent() = runBlocking {
        try {
            client.markNotificationRead(99)
            fail("401 expected")
        } catch (e: ApiException) { assertEquals(401, e.code) }
        assertEquals("session", rejected.remove())
        assertEquals(JsonPrimitive(99), requests.remove().body["id"])
        assertTrue(requests.isEmpty())
    }
}
