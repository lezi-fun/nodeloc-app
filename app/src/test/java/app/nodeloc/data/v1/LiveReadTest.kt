package app.nodeloc.data.v1

import app.nodeloc.data.DiscourseApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicit opt-in. No account, writes, tokens, or feed analytics. */
class LiveReadTest {
    @Test fun liveGuestApi() {
        assumeTrue(System.getenv("NODELOC_LIVE_READS") == "1")
        runBlocking {
            val site = DiscourseApi.site()
            assertTrue(site.categories.isNotEmpty())
            assertTrue(DiscourseApi.authProviders().isNotEmpty())
            DiscourseApi.captcha()
            val recommended = DiscourseApi.feed(FeedQuery(Feed.Recommended))
            assertTrue(recommended.topics.isNotEmpty())
            val second = DiscourseApi.feed(FeedQuery(Feed.Recommended), requireNotNull(recommended.next))
            assertTrue(second.topics.isNotEmpty())
            val latest = DiscourseApi.feed(FeedQuery(Feed.Latest))
            assertEquals("cursor", latest.next?.name)
            val next = DiscourseApi.feed(FeedQuery(Feed.Latest), latest.next)
            assertTrue(next.topics.any { topic -> latest.topics.none { it.id == topic.id } })
            for (kind in listOf(Feed.Hot, Feed.Rising, Feed.Fresh, Feed.Featured)) {
                assertTrue(DiscourseApi.feed(FeedQuery(kind)).topics.isNotEmpty())
            }
            val sample = recommended.topics.first()
            val detail = DiscourseApi.topic(sample.id, "best")
            assertEquals(sample.id, detail.opPost.topicId)
            assertEquals(1, detail.opPost.postNumber)
            assertTrue(DiscourseApi.search("vps").topics.isNotEmpty())
            assertTrue(DiscourseApi.feed(FeedQuery(Feed.Latest, node = "vps")).topics.isNotEmpty())
            assertTrue(DiscourseApi.feed(FeedQuery(Feed.Latest, tag = "AI")).topics.isNotEmpty())
            DiscourseApi.customEmojis()
        }
    }
}
