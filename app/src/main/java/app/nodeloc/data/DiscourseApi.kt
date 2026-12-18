package app.nodeloc.data

import app.nodeloc.data.model.*
import app.nodeloc.data.v1.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

/** Adapter for the community client's existing Compose screens. */
object DiscourseApi : SiteClient(Transport({ SessionStore.token }, SessionRepo::reject)) {
    const val BASE = "https://www.nodeloc.com"
}

open class SiteClient internal constructor(private val api: Transport) {

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: ApiException) {
        null
    }

    private fun segment(value: String) = value.also {
        require(it.isNotBlank() && '/' !in it && it != "." && it != "..")
    }

    suspend fun authProviders() = api.get<ApiAuthProviders>("auth/providers").providers
    suspend fun captcha() = api.get<CaptchaConfig>("auth/captcha")
    suspend fun login(login: String, password: String, totp: String?, captcha: String?): ApiUserEnvelope {
        val body = buildJsonObject {
            put("login", login.trim())
            put("password", password)
            totp?.let { put("code", it) }
            captcha?.let { put("captcha", it) }
            put("trust_device", false)
            put("device", "Android")
        }
        return try {
            decode(api.send("POST", "auth/login", body, bearer = null))
        } catch (e: ApiException) {
            if (e.errorType == "second_factor_required") throw SecondFactorRequiredException()
            throw e
        }
    }

    suspend fun exchange(code: String, verifier: String): ApiUserEnvelope =
        decode(api.send("POST", "auth/app/exchange", buildJsonObject {
            put("code", code)
            put("code_verifier", verifier)
            put("device", "Android")
        }, bearer = null))

    suspend fun logout(bearer: String) {
        api.send("POST", "auth/logout", bearer = bearer)
    }

    suspend fun currentUser(): CurrentUserDto {
        val user = api.get<ApiUserEnvelope>("me").user
        if (user.id <= 0) throw ApiException(0, message = "无法读取用户资料")
        val unread = optional { api.get<ApiNotificationList>("notifications", mapOf("limit" to "1")).unread }
        return user.current(unread ?: SessionRepo.currentUser.value?.unreadNotifications ?: 0)
    }

    suspend fun notifications() = recentNotifications(50)
    suspend fun recentNotifications(limit: Int = 30): NotificationsResponseDto {
        val page = api.get<ApiNotificationList>("notifications", mapOf("limit" to limit.coerceIn(1, 50).toString()))
        return NotificationsResponseDto(page.notifications.map { it.item() }, page.notifications.size)
    }

    suspend fun markNotificationRead(id: Long) {
        api.send("POST", "notifications/read", buildJsonObject { put("id", id) })
    }

    suspend fun markNotificationsRead() {
        api.send("POST", "notifications/read")
    }

    suspend fun checkedIn() = api.get<ApiCheckinStatus>("checkin").checkedInToday
    suspend fun checkIn(): CheckinResponseDto {
        val result = decode<ApiCheckinResult>(api.send("POST", "checkin"))
        return CheckinResponseDto(true, result.points ?: 0, result.day)
    }

    suspend fun site(): SiteDto = coroutineScope {
        val tags = async { optional { api.get<ApiTagList>("tags", mapOf("limit" to "20")) } }
        val memberships = async {
            if (SessionStore.token == null) emptySet() else optional {
                api.get<Memberships>("me/nodes").joined.mapTo(hashSetOf()) { it.slug }
            }.orEmpty()
        }
        val nodes = api.get<ApiNodeList>("nodes").nodes
        val joined = memberships.await()
        SiteDto(nodes.map { it.category().copy(joined = it.joined || it.slug in joined) }, tags.await()?.tags.orEmpty().map {
            TagDto(it.id ?: 0, it.name, it.name)
        }, reasons)
    }

    suspend fun feed(query: FeedQuery, next: PageKey? = null): FeedPage = coroutineScope {
        val nodes = async { SiteRepo.categories().values.associateBy { it.slug } }
        val params = query.params(next)
        if (query.path == "saved") {
            val page = api.get<ApiSavedList>("saved", params)
            val items = page.bookmarks.mapNotNull { b ->
                val topicId = b.topicId?.toLong() ?: return@mapNotNull null
                TopicDto(topicId, b.topicTitle.orEmpty(), categoryId = nodes.await()[b.nodeSlug]?.id ?: 0,
                    excerpt = b.excerpt, author = b.author?.let { UserDto(it.hashCode(), it) },
                    bumpedAt = b.createdAt.orEmpty(), savedPostId = b.postId.toLong())
            }
            FeedPage(items, pageKey(null, page.nextOffset, next))
        } else {
            val page = api.get<ApiTopicList>(query.path, params)
            val directory = nodes.await()
            FeedPage(page.topics.map { it.item(directory[it.nodeSlug]) }, pageKey(page.nextCursor, page.nextOffset, next))
        }
    }

    suspend fun search(query: String): SearchDto {
        val result = api.get<ApiSearchResults>("search", mapOf("q" to query, "limit" to "30", "offset" to "0"))
        val bySlug = SiteRepo.categories().values.associateBy { it.slug }
        return SearchDto(
            topics = result.topics.map { it.item(bySlug[it.nodeSlug]) },
            posts = result.posts.map { SearchPostDto(it.id.toLong(), it.topicId?.toLong() ?: 0,
                it.author.orEmpty(), blurb = it.blurb ?: it.excerpt.orEmpty(), postNumber = it.postNumber ?: 0) },
            users = result.users.map { UserDto(it.username.hashCode(), it.username, it.avatar) },
            categories = result.nodes.mapNotNull { bySlug[it.slug] },
        )
    }

    private suspend fun widgets(posts: List<ApiPost>, topicId: Long, moderate: Boolean, hasLottery: Boolean?): List<PostDto> = coroutineScope {
        val me = SessionRepo.currentUser.value
        posts.filter { it.kind != "action" }.map { post ->
            async {
                val item = post.item(topicId, me, moderate)
                val lottery = if (post.postNumber == 1 && hasLottery != false) optional { lottery(item.id) } else null
                val polls = if ("poll" in post.html) optional {
                    api.get<ApiPollList>("posts/${post.id}/polls").polls
                } else null
                item.copy(lottery = lottery, polls = polls.orEmpty())
            }
        }.awaitAll()
    }

    suspend fun topic(id: Long, sort: String): NestedTopicDto = coroutineScope {
        val thread = async { threadPage(id, 0, sort) }
        val page = api.get<ApiTopicPage>("topics/$id", mapOf("limit" to "1"))
        val first = page.posts.firstOrNull { it.postNumber == 1 }
            ?: throw ApiException(0, message = "未找到话题正文")
        val t = page.topic
        val op = widgets(listOf(first), id, page.permissions?.moderate == true, t.hasLottery).first()
        val detail = TopicDetailDto(id, t.title, views = t.views ?: 0, postsCount = 1 + (t.replyCount ?: 0),
            categoryId = SiteRepo.categories().values.firstOrNull { it.slug == t.nodeSlug }?.id ?: 0,
            isNestedView = true, isPostVoting = true, tags = t.tags.map { TagDto(name = it) },
            canReply = page.permissions?.reply ?: !t.closed, following = t.viewerFollowing == true)
        val roots = thread.await()
        NestedTopicDto(detail, op, roots.posts.tree(id, SessionRepo.currentUser.value, page.permissions?.moderate == true),
            roots.nextOffset ?: 0, sort, sort, roots.nextOffset != null)
    }

    private suspend fun threadPage(id: Long, offset: Int, sort: String) = api.get<ApiThreadPage>(
        "topics/$id/thread", mapOf("sort" to sort, "offset" to offset.toString(), "limit" to "20"))

    suspend fun nestedTopicPage(id: Long, offset: Int, sort: String): NestedTopicPageDto {
        val page = threadPage(id, offset, sort)
        return NestedTopicPageDto(page.posts.tree(id, SessionRepo.currentUser.value),
            (page.nextOffset ?: 0) > offset, page.nextOffset ?: 0, sort, sort)
    }

    suspend fun nestedChildren(id: Long, number: Int, after: Int = 0): NestedChildrenDto {
        val page = api.get<ApiThreadPage>("topics/$id/thread", mapOf(
            "parent" to number.toString(), "after" to after.toString(), "limit" to "20"))
        return NestedChildrenDto(page.posts.filter { it.postNumber != number }.tree(id, SessionRepo.currentUser.value),
            page.nextAfter ?: 0, (page.nextAfter ?: 0) > after)
    }

    suspend fun postTopicTimings(topicId: Long, timings: Map<Int, Long>, topicTimeMs: Long, session: String) {
        val furthest = timings.keys.maxOrNull() ?: return
        api.send("PUT", "topics/$topicId/read", buildJsonObject {
            put("post_number", furthest)
            put("seconds", (topicTimeMs / 1000).coerceAtLeast(1))
        }, bearer = session)
    }

    suspend fun votePost(postId: Long, direction: String, remove: Boolean): ApiVoteResult =
        decode(api.send("PUT", "posts/$postId/vote", buildJsonObject {
            put("value", if (remove) 0 else if (direction == "up") 1 else -1)
        }))

    suspend fun votePoll(id: Int, selected: Set<Int>): ApiPoll {
        val result = api.send("PUT", "polls/$id/votes", buildJsonObject {
            putJsonArray("option_ids") { selected.forEach { add(it) } }
        })
        return decode<ApiPollEnvelope>(result).poll ?: throw ApiException(0, message = "请刷新后查看投票结果")
    }

    suspend fun lottery(postId: Long) = api.get<ApiLotteryEnvelope>("posts/$postId/lottery").lottery?.item(postId)
    suspend fun lotteryParticipate(id: Long, quantity: Int, random: Boolean, key: String) {
        api.send("POST", "lotteries/$id/tickets", buildJsonObject {
            put("tickets", if (random) 0 else quantity)
            put("random", random)
        }, key = key)
    }

    suspend fun setTopicFollowing(topicId: Long, enabled: Boolean) {
        api.send("PUT", "topics/$topicId/follow", buildJsonObject {
            put("level", if (enabled) "watching" else "normal")
        })
    }

    suspend fun bookmarkPost(postId: Long): Long {
        api.send("PUT", "posts/$postId/bookmark")
        return postId
    }

    suspend fun deleteBookmark(id: Long) { api.send("DELETE", "posts/$id/bookmark") }
    suspend fun getPost(id: Long) = api.get<ApiRaw>("posts/$id/raw")
    suspend fun editPost(id: Long, raw: String) {
        api.send("PATCH", "posts/$id", buildJsonObject { put("raw", raw) })
    }
    suspend fun deletePost(id: Long) { api.send("DELETE", "posts/$id") }
    suspend fun recoverPost(id: Long) { api.send("POST", "posts/$id/restore") }
    suspend fun setPostLocked(id: Long, locked: Boolean) {
        api.send("PUT", "posts/$id/flags", buildJsonObject { put("locked", locked) })
    }
    suspend fun flagPost(id: Long, reasonId: Int, note: String?) {
        api.send("POST", "posts/$id/reports", buildJsonObject {
            put("reason", reports[reasonId - 10].first)
            note?.takeIf { it.isNotBlank() }?.let { put("note", it) }
        })
    }

    suspend fun customEmojis(): List<CustomEmojiDto> {
        val catalog = api.get<ApiEmojiCatalog>("emojis")
        val packs = catalog.packs.filter { it.enabled }.flatMap { pack ->
            pack.emojis.map { CustomEmojiDto(it.code.ifEmpty { it.name }, it.url, pack.name) }
        }
        return (packs + catalog.emojis.map { CustomEmojiDto(it.key, it.value, "custom") }).distinctBy { it.name }
    }

    suspend fun uploadAttachment(file: File, mimeType: String): UploadResponseDto {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("kind", if (mimeType.startsWith("image/")) "image" else "attachment")
            .addFormDataPart("file", file.name, file.asRequestBody(mimeType.toMediaType())).build()
        val response = api.execute(api.request("uploads", method = "POST", body = body))
        val result = decode<ApiUploadEnvelope>(response).upload
        return UploadResponseDto(url = result.url, originalFilename = result.filename)
    }

    suspend fun createPost(topicId: Long, raw: String, replyTo: Int?): ApiCreatedReply =
        decode(api.send("POST", "topics/$topicId/posts", buildJsonObject {
            put("raw", raw)
            replyTo?.let { put("reply_to_post_number", it) }
        }))

    suspend fun setMembership(node: String, joined: Boolean) {
        api.send(if (joined) "PUT" else "DELETE", "nodes/${segment(node)}/membership")
        SiteRepo.invalidate()
    }

    suspend fun posting(node: String) = api.get<ApiNodeDetail>("nodes/${segment(node)}").posting
    suspend fun createTopic(title: String, raw: String, node: String, tags: List<String>): ApiCreatedTopic =
        decode(api.send("POST", "topics", buildJsonObject {
            put("title", title)
            put("raw", raw)
            put("node", segment(node))
            if (tags.isNotEmpty()) putJsonArray("tags") { tags.forEach { add(it) } }
        }))

    suspend fun profile(username: String): Pair<UserProfileDto, UserSummaryDto?> {
        val data = api.get<ApiUserEnvelope>("users/${segment(username)}")
        val u = data.user
        val profile = UserProfileDto(u.id.toLong(), u.username, u.name.orEmpty(), u.avatarPath,
            title = u.title, trustLevel = u.trustLevel ?: 0, admin = u.isAdmin, moderator = u.isModerator,
            bioExcerpt = u.bioRaw, bioCooked = u.bioHtml, website = u.website, location = u.location,
            createdAt = u.createdAt.orEmpty(), lastSeenAt = u.lastSeenAt, badgeCount = u.achievementCount ?: 0,
            totalFollowers = u.followerCount ?: 0, totalFollowing = u.followingCount ?: 0,
            following = u.viewerFollowing == true, canMessage = u.canMessage != false)
        return profile to data.stats?.let {
            UserSummaryDto(likesReceived = it.votesReceived ?: 0, topicCount = it.topicCount ?: 0,
                postCount = it.postCount ?: 0, daysVisited = it.daysVisited ?: 0)
        }
    }

    suspend fun follow(username: String, active: Boolean) {
        api.send(if (active) "PUT" else "DELETE", "users/${segment(username)}/follow")
    }

    suspend fun userActions(username: String): List<UserActionDto> {
        val response = api.get<JsonObject>("users/${segment(username)}/posts", mapOf("limit" to "30"))
        return (response["posts"] as? JsonArray).orEmpty().mapNotNull { entry ->
            fun value(name: String) = (entry.jsonObject[name] as? JsonPrimitive)?.contentOrNull
            UserActionDto(value("excerpt") ?: value("html")?.let { org.jsoup.Jsoup.parse(it).text() }, 4,
                value("created_at").orEmpty(), value("topic_title").orEmpty(),
                value("topic_id")?.toLongOrNull() ?: return@mapNotNull null, value("post_number")?.toIntOrNull() ?: 0)
        }.distinctBy { it.topicId to it.postNumber }
    }

    private val chatChanges = kotlinx.coroutines.flow.MutableStateFlow(0)
    val chatRevision: kotlinx.coroutines.flow.StateFlow<Int> = chatChanges

    suspend fun listen() = coroutineScope {
        val signals = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        launch {
            for (signal in signals) {
                SessionRepo.refresh()
                delay(1_000)
            }
        }
        var wait = 2_000L
        while (isActive && SessionStore.token != null) {
            val start = System.nanoTime()
            api.listen {
                if (it != "unread") chatChanges.value++
                if (it != "chat") signals.trySend(Unit)
            }
            wait = if (System.nanoTime() - start > 30_000_000_000L) 2_000L else (wait * 2).coerceAtMost(60_000)
            delay(wait)
        }
        signals.close()
    }

    suspend fun chat() = api.get<ApiChatOverview>("chat")
    suspend fun messages(path: String, before: Int? = null) = api.get<ApiChatPage>(path, buildMap {
        put("limit", "50")
        put("read", "0")
        before?.let { put("before", it.toString()) }
    })

    suspend fun markChatRead(conversationId: Int, messageId: Int) {
        api.send("PUT", "chat/conversations/$conversationId/read", buildJsonObject { put("message_id", messageId) })
    }

    suspend fun sendMessage(path: String, raw: String): ApiChatSent =
        decode(api.send("POST", path, buildJsonObject { put("raw", raw) }))

    suspend fun sendPrivateMessage(username: String, title: String, raw: String) {
        sendMessage("messages/${segment(username)}", "$title\n\n$raw")
    }
}
