package app.nodeloc.data.v1

import app.nodeloc.data.model.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class Feed(val label: String, val path: String = "topics", val params: Map<String, String> = emptyMap()) {
    Recommended("推荐", "feed/personal"),
    Latest("最新"),
    Fresh("新鲜", params = mapOf("sort" to "fresh")),
    Hot("热门", params = mapOf("sort" to "hot")),
    Rising("上升", params = mapOf("sort" to "rising")),
    Featured("精选", params = mapOf("featured" to "1")),
    Joined("已加入", params = mapOf("joined" to "1")),
    Saved("收藏", "saved"),
}

data class FeedQuery(val feed: Feed, val node: String? = null, val tag: String? = null) {
    val path get() = if (node != null || tag != null) "topics" else feed.path

    fun params(next: PageKey?) = buildMap {
        put("limit", "30")
        if (node != null) put("node", node)
        if (tag != null) put("tag", tag)
        if (node == null && tag == null) putAll(feed.params)
        next?.let { put(it.name, it.value) }
    }
}

data class PageKey(val name: String, val value: String)
data class FeedPage(val topics: List<TopicDto>, val next: PageKey?)

fun pageKey(cursor: String?, offset: Int?, previous: PageKey?): PageKey? {
    val next = when {
        !cursor.isNullOrBlank() -> PageKey("cursor", cursor)
        offset != null && offset > 0 -> PageKey("offset", offset.toString())
        else -> null
    }
    return next?.takeUnless { it == previous }
}

fun ApiUser.current(unread: Int) = CurrentUserDto(
    id, username, avatarPath, trustLevel ?: 0, unreadNotifications = unread,
    admin = isAdmin, moderator = isModerator,
)

fun ApiNode.category() = CategoryDto(
    id, name, color?.removePrefix("#") ?: "009966", slug,
    uploadedLogo = logoUrl?.let { UploadedLogoDto(it) }, parentCategoryId = parentId,
    topicCount = topicCount ?: 0, joined = joined,
)

fun ApiTopicSummary.item(node: CategoryDto?): TopicDto {
    val user = author?.let { UserDto(authorId ?: it.hashCode(), it, authorAvatar) }
    return TopicDto(
        id.toLong(), title, postsCount = (replyCount ?: 0) + 1, likeCount = voteScore ?: 0,
        categoryId = node?.id ?: 0, nodeName = nodeName ?: node?.name, views = views ?: 0,
        pinned = pinned, featured = featured, unreadCount = unreadCount,
        bumpedAt = lastPostedAt ?: createdAt.orEmpty(), tags = tags.map { TagDto(name = it) },
        author = user, posters = listOfNotNull(user?.let { PosterRef(it.id) }),
        excerpt = excerpt.takeUnless { adult },
        cover = (cardMedia?.images?.firstOrNull()?.url ?: cardMedia?.video?.poster ?: imageUrl)
            .takeUnless { adult },
    )
}

internal val reports = listOf(
    "spam" to "垃圾信息", "inappropriate" to "不当内容", "harassment" to "骚扰",
    "off_topic" to "偏离话题", "illegal" to "违法内容", "copyright" to "侵犯版权", "other" to "其他",
)
internal val reasons = reports.mapIndexed { i, pair ->
    PostActionTypeDto(10 + i, pair.second, isFlag = true, requireMessage = pair.first == "other")
}

fun direction(vote: Int): String? = when {
    vote > 0 -> "up"
    vote < 0 -> "down"
    else -> null
}

fun ApiPost.item(topicId: Long, me: CurrentUserDto?, moderate: Boolean = false): PostDto {
    val own = me != null && authorId == me.id
    val replies = (replies ?: replyCount).coerceAtLeast(0)
    val canManage = me != null && (moderate || me.isStaff)
    return PostDto(
        id = id.toLong(), topicId = topicId, username = author,
        nickname = authorName.takeIf { it.isNotBlank() && it != author },
        avatarTemplate = authorAvatar, postNumber = postNumber, createdAt = createdAt.orEmpty(),
        cooked = html, isLocalized = translated && !originalHtml.isNullOrBlank(),
        originalHtml = originalHtml, locale = sourceLocale,
        replyToPostNumber = replyToPostNumber, replyCount = replyCount,
        directReplyCount = replies, totalDescendantCount = replies,
        postVotingVoteCount = upvotes - downvotes, postVotingUserVotedDirection = direction(viewerVote),
        postVotingHasVotes = upvotes + downvotes > 0, bookmarked = viewerBookmarked,
        bookmarkId = id.toLong().takeIf { viewerBookmarked },
        userTitle = authorTitle, mobileSource = postedVia?.deviceModel,
        titleStyle = authorTitleStyle?.let {
            BadgeStyleDto(name = authorTitle.orEmpty(), customStyle = BadgeCustomStyleDto(it.color, it.effect))
        },
        yours = own, canEdit = canEdit ?: ((own || canManage) && !deleted && !locked),
        canDelete = canDelete ?: ((own || canManage) && !deleted && postNumber > 1),
        canRecover = deleted && canManage, hidden = hidden, locked = locked,
        deletedAt = if (deleted) editedAt ?: createdAt.orEmpty() else null,
        actionsSummary = if (me != null && !own && !deleted) reasons.map { ActionSummaryDto(it.id, canAct = true) }
            else emptyList(),
    )
}

/** Build the tree iteratively from the server's preorder. A child page may
 * start below depth one. Ignore action records and repeated ids. */
fun List<ApiPost>.tree(topicId: Long, me: CurrentUserDto?, moderate: Boolean = false): List<PostDto> {
    val roots = mutableListOf<PostDto>()
    val stack = ArrayDeque<Pair<Int, PostDto>>()
    val seen = hashSetOf<Int>()
    fun finish() {
        val child = stack.removeLast().second
        if (stack.isEmpty()) roots.add(child) else {
            val (depth, parent) = stack.removeLast()
            val children = parent.children.orEmpty() + child
            stack.addLast(depth to parent.copy(children = children,
                totalDescendantCount = maxOf(parent.totalDescendantCount, children.size)))
        }
    }
    for (entry in this) {
        if (entry.kind == "action" || entry.postNumber == 1 || !seen.add(entry.id)) continue
        val depth = entry.depth ?: 1
        while (stack.isNotEmpty() && stack.last().first >= depth) finish()
        stack.addLast(depth to entry.item(topicId, me, moderate))
    }
    while (stack.isNotEmpty()) finish()
    return roots
}

fun ApiLottery.item(parentId: Long) = LotteryDto(
    id = id.toLong(), postId = parentId, title = title.orEmpty(), status = status ?: "open",
    membersOnly = membersOnly, viewerIsMember = viewerIsMember,
    drawAt = drawAt.orEmpty(), minParticipants = minParticipants ?: 0, maxParticipants = maxParticipants ?: Int.MAX_VALUE,
    minTicketsPerUser = minTickets ?: 1, maxTicketsPerUser = maxTickets ?: 1,
    ticketsCount = ticketCount ?: 0, participantsCount = participantCount ?: 0,
    userTickets = myTickets ?: 0, isParticipating = (myTickets ?: 0) > 0,
    levels = prizes.mapIndexed { i, p -> LotteryLevelDto(i + 1, p.name.orEmpty(), p.prize.orEmpty(), p.quantity ?: 0) },
    participants = participants.map { LotteryParticipantDto(it.username.orEmpty(), it.avatarUrl, it.tickets ?: 0) },
    winners = prizes.flatMap { p -> p.winners.map {
        LotteryWinnerDto(it.username.orEmpty(), it.avatarUrl, p.name.orEmpty(), p.prize.orEmpty())
    } },
)

fun ApiNotification.item(): NotificationDto {
    fun field(key: String) = ((data as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull
    val title = topicTitle ?: field("excerpt") ?: field("title") ?: field("body")
    return NotificationDto(
        id.toLong(), when (kind) {
            "mention" -> 1
            "reply" -> 2
            "vote" -> 5
            "message" -> 6
            "watching", "node_topic", "node_hot_topic", "followed_topic" -> 9
            else -> 0
        }, read = read, createdAt = createdAt.orEmpty(), postNumber = postNumber,
        topicId = topicId?.toLong(), actingUserAvatarTemplate = actorAvatar, actingUserName = actor,
        fancyTitle = title, data = NotificationDataDto(title, actor, actor, count = actorCount),
        kind = kind,
    )
}
