package app.nodeloc.data.v1

import app.nodeloc.data.httpError
import app.nodeloc.data.model.CurrentUserDto
import app.nodeloc.data.model.TopicDto
import app.nodeloc.ui.components.showTotals
import app.nodeloc.ui.screens.ReadingList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NativeApiTest {
    @Test fun stableUpdateNeverOffersADowngradeToDevUsers() {
        val manager = app.nodeloc.data.AppUpdateManager
        assertFalse(manager.isNewerVersion("0.3.4", "0.3.5-dev"))
        assertTrue(manager.isNewerVersion("0.3.5", "0.3.5-dev"))
        assertFalse(manager.isNewerVersion("0.3.5", "0.3.5"))
        assertTrue(manager.isNewerVersion("0.4.0", "v0.3.5"))
    }

    @Test fun eachFeedUsesItsOwnContinuation() {
        val recommended = FeedQuery(Feed.Recommended)
        assertEquals("feed/personal", recommended.path)
        assertEquals(mapOf("limit" to "30", "offset" to "11"), recommended.params(pageKey(null, 11, null)))
        assertEquals("hot", FeedQuery(Feed.Hot).params(null)["sort"])
        assertEquals("rising", FeedQuery(Feed.Rising).params(null)["sort"])
        val cursor = pageKey("A/+==", null, null)
        val fresh = FeedQuery(Feed.Fresh)
        assertEquals(mapOf("sort" to "fresh", "limit" to "30", "cursor" to "A/+=="), fresh.params(cursor))
        assertNull(pageKey("A/+==", null, cursor))
        assertNull(pageKey("", 0, null))
        assertEquals("1", FeedQuery(Feed.Featured).params(null)["featured"])
        assertEquals("1", FeedQuery(Feed.Joined).params(null)["joined"])
        assertEquals("saved", FeedQuery(Feed.Saved).path)
        assertEquals("vps", FeedQuery(Feed.Latest, node = "vps").params(null)["node"])
    }

    @Test fun failedPageRetainsRowsAndCursorAndRetryDeduplicates() = runBlocking {
        val feed = ReadingList(FeedQuery(Feed.Latest))
        val first = TopicDto(12, "First")
        val next = PageKey("cursor", "next")
        feed.load(true) { _, _ -> FeedPage(listOf(first, first), next) }
        feed.load(false) { _, _ -> error("offline") }
        assertEquals(listOf(first), feed.rows)
        assertEquals("offline", feed.error)
        assertEquals(next, feed.next)
        feed.load(false) { _, cursor ->
            assertEquals(next, cursor)
            FeedPage(listOf(first, TopicDto(42, "Second")), null)
        }
        assertNull(feed.error)
        assertEquals(listOf(12L, 42L), feed.rows.map { it.id })
        assertNull(feed.next)
        feed.load(false) { _, _ -> fail("end of list").let { error("unexpected request") } }
    }

    @Test fun failedRefreshKeepsPreviousPageAndRetriesFromBeginning() = runBlocking {
        val feed = ReadingList(FeedQuery(Feed.Fresh))
        val first = TopicDto(12, "First")
        val next = PageKey("cursor", "page2")
        feed.load(true) { _, _ -> FeedPage(listOf(first), next) }
        feed.load(true) { _, _ -> error("offline") }
        assertTrue(feed.refreshFailed)
        assertEquals(listOf(first), feed.rows)
        assertEquals(next, feed.next)
        feed.load(true) { _, cursor ->
            assertNull(cursor)
            FeedPage(listOf(TopicDto(42, "New")), null)
        }
        assertFalse(feed.refreshFailed)
        assertEquals(listOf(42L), feed.rows.map { it.id })
    }

    @Test fun cancelledSwitchCanResume() = runBlocking {
        val feed = ReadingList(FeedQuery(Feed.Hot))
        try {
            feed.load(true) { _, _ -> throw CancellationException() }
            fail("cancellation was swallowed")
        } catch (_: CancellationException) { }
        assertFalse(feed.loading)
        assertNull(feed.error)
        assertFalse(feed.loaded)
    }

    @Test fun searchAndListTolerateNullsAndUnknownFields() {
        val result = decode<ApiTopicList>("""{"topics":[{"id":7,"title":"Hello","node_slug":"vps",
            "author_id":19,"author":"a","tags":null,"reply_count":4,"card_media":{"images":[{"url":"img"}]},
            "featured":true,"unread_count":2,"extra":{} }],"next_offset":13}""")
        val item = result.topics.single().item(ApiNode(8, slug = "vps").category())
        assertEquals(8, item.categoryId)
        assertEquals(5, item.postsCount)
        assertEquals("img", item.cover)
        assertEquals(2, item.unreadCount)
        assertEquals("a", item.author?.username)
        assertTrue(item.featured)
        assertEquals(13, result.nextOffset)
        assertNull(result.topics.single().copy(adult = true).item(null).cover)
    }

    @Test fun rebuildsThreadWithoutDuplicatingParentOrActions() {
        val thread = decode<ApiThreadPage>("""{"posts":[
          {"id":1,"post_number":1,"depth":0},{"id":3,"post_number":2,"depth":1},
          {"id":4,"post_number":3,"depth":2,"author":"user","author_name":"昵称","author_id":42,
           "html":"translated","original_html":"original","translated":true,"viewer_bookmarked":true,
           "upvotes":8,"downvotes":2,"viewer_vote":-1,"posted_via":{"device_model":"Device"}},
          {"id":4,"post_number":3,"depth":2},{"id":5,"kind":"action","depth":2},
          {"id":6,"post_number":4,"depth":3},{"id":7,"post_number":5,"depth":1}
        ],"next_after":123,"next_offset":8}""")
        val roots = thread.posts.tree(121, CurrentUserDto(42,"user"))
        assertEquals(listOf(3L,7L), roots.map { it.id })
        val child = roots.first().children!!.single()
        assertEquals(6L, child.children!!.single().id)
        assertEquals(121L, child.topicId)
        assertEquals("昵称", child.nickname)
        assertTrue(child.yours)
        assertEquals("original", child.originalHtml)
        assertEquals(6, child.postVotingVoteCount)
        assertEquals("down", child.postVotingUserVotedDirection)
        assertEquals(4L, child.bookmarkId)
        assertEquals("Device", child.mobileSource)
        assertEquals(123, thread.nextAfter)
        assertEquals(8, thread.nextOffset)
    }

    @Test fun respectsExplicitPermissions() {
        val post = ApiPost(22, authorId = 9, postNumber = 3, canEdit = false, canDelete = false)
        val mapped = post.item(4, CurrentUserDto(9, "owner"), true)
        assertFalse(mapped.canEdit)
        assertFalse(mapped.canDelete)
        assertTrue(mapped.actionsSummary.isEmpty())
        assertFalse(post.item(4, null).canEdit)
    }

    @Test fun newErrorEnvelopeAndOldMessages() {
        val e = httpError(401, """{"error":{"code":"second_factor_required","message":"需要二次验证"}}""")
        assertEquals("second_factor_required", e.errorType)
        assertEquals("需要二次验证", e.message)
        assertEquals("请选择标签", httpError(422, """{"error":{"fields":{"tags":"请选择标签"}}}""").message)
        assertEquals("legacy", httpError(403, """{"errors":["legacy"]}""").message)
        assertFalse(httpError(500, "<html>bad gateway</html>").message!!.contains("html"))
    }

    @Test fun notificationKindAndActorArePreserved() {
        val page = decode<ApiNotificationList>("""{"unread":1,"notifications":[
          {"id":19,"kind":"message","actor":"sender","data":{"excerpt":"Hi"},"read":false}]}""")
        val message = page.notifications.single().item()
        assertEquals(6, message.notificationType)
        assertEquals("sender", message.actingUserName)
        assertEquals("Hi", message.fancyTitle)
        assertEquals(1, page.unread)
    }

    @Test fun newerPollPolicyWinsAndClosedPollDoesNotOverrideHiddenResults() {
        val poll = decode<ApiPoll>("""{"results_visibility":"after_close","results":"always","voted":true}""")
        assertFalse(poll.showTotals())
        assertTrue(poll.copy(closed = true).showTotals())
        assertFalse(poll.copy(closed = true, resultsVisible = false).showTotals())
        assertFalse(poll.copy(resultsVisibility = null, results = "on_vote", voted = false).showTotals())
    }

    @Test fun requestsKeepBearerOnSiteAndEncodeQueryValues() {
        val client = Transport({ "test-session" }, {})
        val req = client.request("topics", mapOf("tag" to "a & b", "cursor" to "x+/="))
        assertEquals("www.nodeloc.com", req.url.host)
        assertEquals("/api/v1/topics", req.url.encodedPath)
        assertEquals("Bearer test-session", req.header("Authorization"))
        assertEquals("a & b", req.url.queryParameter("tag"))
        assertEquals("x+/=", req.url.queryParameter("cursor"))
        assertNull(client.request("auth/login", bearer = null).header("Authorization"))
        assertThrows(IllegalArgumentException::class.java) { client.request("../other") }
    }
}
