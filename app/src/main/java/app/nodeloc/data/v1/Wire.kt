// Wire format adapted from nodeloc/nodeloc-android e1d75f2, MIT © 2026 NodeLoc.
// See LICENSE-NodeLoc. Keep wire names here, and UI-specific defaults in Mapping.kt.
package app.nodeloc.data.v1

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class ApiUser(
    val id: Int = 0,
    val username: String = "",
    val name: String? = null,
    val role: String? = null,
    val trustLevel: Int? = null,
    val tierName: String? = null,
    val title: String? = null,
    val createdAt: String? = null,
    val email: String? = null,
    val emailVerified: Boolean? = null,
    val bioRaw: String? = null,
    val bioHtml: String? = null,
    val website: String? = null,
    val location: String? = null,
    val avatarUrl: String? = null,
    val avatar: String? = null,
    val coverUrl: String? = null,
    val lastSeenAt: String? = null,
    val followerCount: Int? = null,
    val followingCount: Int? = null,
    val viewerFollowing: Boolean? = null,
    val viewerBlocked: Boolean? = null,
    val canMessage: Boolean? = null,
    val messageNote: String? = null,
    val achievementCount: Int? = null,
    val ownedNodes: List<ApiNodeRef> = emptyList(),
    val locale: String? = null,
) {
    val isAdmin: Boolean get() = role == "admin"
    val isModerator: Boolean get() = role == "moderator" || role == "admin"
    val avatarPath: String? get() = avatarUrl ?: avatar
}

@Serializable
data class ApiUserEnvelope(val user: ApiUser = ApiUser(), val token: String? = null, val stats: ApiUserStats? = null)

@Serializable
data class ApiUserStats(
    val daysVisited: Int? = null,
    val postCount: Int? = null,
    val topicCount: Int? = null,
    val votesReceived: Int? = null,
)

@Serializable
data class ApiNodeRef(val slug: String = "", val name: String? = null)


@Serializable
data class ApiTopicSummary(
    val id: Int,
    val title: String = "",
    val excerpt: String? = null,
    val nodeSlug: String? = null,
    val nodeName: String? = null,
    val author: String? = null,
    val authorId: Int? = null,
    val authorAvatar: String? = null,
    val tags: List<String> = emptyList(),
    val closed: Boolean = false,
    val pinned: Boolean = false,
    val featured: Boolean = false,
    val views: Int? = null,
    val replyCount: Int? = null,
    val voteScore: Int? = null,
    val lastPostedAt: String? = null,
    val createdAt: String? = null,
    val lastReadPostNumber: Int? = null,
    val unreadCount: Int = 0,
    val imageUrl: String? = null,
    val images: List<String>? = null,
    val cardMedia: ApiCardMedia? = null,
    val firstPostId: Int? = null,
    val viewerVote: Int? = null,
    val adult: Boolean = false,
    val special: ApiTopicSpecial? = null,
)

@Serializable
data class ApiTopicSpecial(
    val kind: String = "",
    val ended: Boolean = false,
    val prize: String? = null,
    val participants: Int? = null,
    val drawAt: String? = null,
    val voters: Int? = null,
    val multiple: Boolean = false,
    val leading: ApiPollLeading? = null,
    val closesAt: String? = null,
    val total: Int? = null,
    val count: Int? = null,
    val claimed: Int? = null,
    val condition: String? = null,
    val tradeKind: String? = null,
    val priceCents: Long? = null,
    val status: String? = null,
    val wanted: Int? = null,
)

@Serializable
data class ApiPollLeading(val option: String = "", val percent: Int = 0)

@Serializable
data class ApiCardMedia(
    val images: List<ApiCardImage> = emptyList(),
    val video: ApiCardVideo? = null,
)

@Serializable
data class ApiCardVideo(
    val provider: String = "",
    val url: String? = null,
    val poster: String? = null,
    val w: Int? = null,
    val h: Int? = null,
)

@Serializable
data class ApiCardImage(
    val url: String = "",
    val originalUrl: String? = null,
    val w: Int? = null,
    val h: Int? = null,
)

@Serializable
data class ApiTopicList(
    val topics: List<ApiTopicSummary>,
    val nextCursor: String? = null,
    val nextOffset: Int? = null,
)

@Serializable
data class ApiPost(
    val id: Int,
    val postNumber: Int = 0,
    val author: String = "",
    val authorName: String = "",
    val authorId: Int? = null,
    val authorAvatar: String? = null,
    val authorTitleStyle: TitleStyle? = null,
    val authorTitle: String? = null,
    val replyToPostNumber: Int? = null,
    val kind: String = "post",
    val actionCode: String? = null,
    val html: String = "",
    val upvotes: Int = 0,
    val downvotes: Int = 0,
    val replyCount: Int = 0,
    val version: Int = 1,
    val editedAt: String? = null,
    val deleted: Boolean = false,
    val hidden: Boolean = false,
    val locked: Boolean = false,
    val collapsed: Boolean = false,
    val viewerVote: Int = 0,
    val viewerBookmarked: Boolean = false,
    val canEdit: Boolean? = null,
    val canDelete: Boolean? = null,
    val createdAt: String? = null,
    val depth: Int? = null,
    val replies: Int? = null,
    val sourceLocale: String? = null,
    val sourceName: String? = null,
    val translated: Boolean = false,
    val originalHtml: String? = null,
    val postedVia: Device? = null,
)

@Serializable
data class ApiTopicDetail(
    val id: Int = 0,
    val title: String = "",
    val hasLottery: Boolean? = null,
    val titleTranslated: Boolean = false,
    val originalTitle: String? = null,
    val nodeSlug: String? = null,
    val nodeName: String? = null,
    val author: String? = null,
    val tags: List<String> = emptyList(),
    val closed: Boolean = false,
    val pinned: Boolean = false,
    val featured: Boolean = false,
    val views: Int? = null,
    val replyCount: Int? = null,
    val highestPostNumber: Int? = null,
    val voteScore: Int? = null,
    val createdAt: String? = null,
    val viewerFollowing: Boolean? = null,
    val canAccept: Boolean? = null,
)

@Serializable
data class ApiTopicPermissions(val reply: Boolean = false, val moderate: Boolean = false)

@Serializable
data class ApiTopicPage(
    val topic: ApiTopicDetail = ApiTopicDetail(),
    val posts: List<ApiPost> = emptyList(),
    val nextAfter: Int? = null,
    val permissions: ApiTopicPermissions? = null,
)

@Serializable
data class ApiThreadPage(
    val posts: List<ApiPost> = emptyList(),
    val nextAfter: Int? = null,
    val maxDepth: Int? = null,
    val nextCursor: String? = null,
    val nextOffset: Int? = null,
    val hasMore: Boolean? = null,
)

@Serializable
data class ApiNode(
    val id: Int,
    val parentId: Int? = null,
    val slug: String = "",
    val name: String = "",
    val description: String? = null,
    val color: String? = null,
    val logoUrl: String? = null,
    val bannerUrl: String? = null,
    val visibility: String? = null,
    val topicCount: Int? = null,
    val postCount: Int? = null,
    val memberCount: Int? = null,
    val ownerId: Int? = null,
    val joined: Boolean = false,
    val notificationLevel: String? = null,
)

@Serializable
data class ApiNodeList(val nodes: List<ApiNode> = emptyList())

@Serializable
data class Memberships(val joined: List<ApiNodeRef> = emptyList())

@Serializable
data class ApiNodeDetail(
    val node: ApiNode? = null,
    val bannerUrl: String? = null,
    val permissions: JsonObject? = null,
    val posting: ApiNodePosting? = null,
)

@Serializable
data class ApiNodePosting(
    val minTags: Int = 0,
    val tagsRestricted: Boolean = false,
    val tagOptions: List<String> = emptyList(),
)

@Serializable
data class ApiNotification(
    val id: Int,
    val kind: String = "",
    val actor: String? = null,
    val actorAvatar: String? = null,
    val postId: Int? = null,
    val actorCount: Int = 1,
    val topicId: Int? = null,
    val topicTitle: String? = null,
    val postNumber: Int? = null,
    val data: JsonElement? = null,
    val read: Boolean = false,
    val createdAt: String? = null,
)

@Serializable
data class ApiNotificationList(
    val notifications: List<ApiNotification> = emptyList(),
    val unread: Int = 0,
    val nextBefore: Long? = null,
)

@Serializable
data class ApiSaved(
    val id: Int = 0,
    val postId: Int = 0,
    val postNumber: Int? = null,
    val topicId: Int? = null,
    val topicTitle: String? = null,
    val excerpt: String? = null,
    val author: String? = null,
    val nodeSlug: String? = null,
    val createdAt: String? = null,
    val folderId: Int? = null,
    val note: String? = null,
)

@Serializable
data class ApiSavedList(val bookmarks: List<ApiSaved> = emptyList(), val total: Int? = null, val nextOffset: Int? = null)

@Serializable
data class ApiUpload(
    val id: Int = 0,
    val url: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val image: Boolean = true,
    val filename: String? = null,
    val size: Long? = null,
)

@Serializable
data class ApiUploadEnvelope(val upload: ApiUpload = ApiUpload())

@Serializable
data class ApiPollOption(val id: Int = 0, val text: String = "", val votes: Int? = null, val chosen: Boolean = false)

@Serializable
data class ApiPoll(
    val id: Int = 0,
    val postId: Int? = null,
    val name: String = "poll",
    val type: String? = null,
    val min: Int? = null,
    val max: Int? = null,
    val results: String? = null,
    val public: Boolean = false,
    val closeAt: String? = null,
    val closed: Boolean = false,
    val voters: Int? = null,
    val voted: Boolean = false,
    val resultsVisible: Boolean = true,
    val options: List<ApiPollOption> = emptyList(),
    val multiple: Boolean? = null,
    val maxChoices: Int? = null,
    val closesAt: String? = null,
    val closedAt: String? = null,
    val resultsVisibility: String? = null,
    val publicVoters: Boolean? = null,
    val allowChangeVote: Boolean? = null,
    val canChangeVote: Boolean? = null,
    val canClose: Boolean? = null,
)

@Serializable
data class ApiPollList(val polls: List<ApiPoll> = emptyList())

@Serializable
data class ApiPollEnvelope(val poll: ApiPoll? = null)

@Serializable
data class ApiLotteryHolder(
    val username: String? = null,
    val avatarUrl: String? = null,
    val tickets: Int? = null,
    val joinedAt: String? = null,
    val refunded: Boolean = false,
    val won: Boolean = false,
    val prizeName: String? = null,
)

@Serializable
data class ApiLotteryPrize(
    val name: String? = null,
    val prize: String? = null,
    val quantity: Int? = null,
    val winners: List<ApiLotteryHolder> = emptyList(),
)

@Serializable
data class ApiLottery(
    val id: Int = 0,
    val postId: Int? = null,
    val title: String? = null,
    val status: String? = null,
    val drawAt: String? = null,
    val drawnAt: String? = null,
    val minTickets: Int? = null,
    val maxTickets: Int? = null,
    val minParticipants: Int? = null,
    val maxParticipants: Int? = null,
    val minTrustLevel: Int? = null,
    val membersOnly: Boolean = false,
    val viewerIsMember: Boolean? = null,
    val participantCount: Int? = null,
    val ticketCount: Int? = null,
    val myTickets: Int? = null,
    val prizes: List<ApiLotteryPrize> = emptyList(),
    val participants: List<ApiLotteryHolder> = emptyList(),
)

@Serializable
data class ApiLotteryEnvelope(val lottery: ApiLottery? = null)

@Serializable
data class ApiCheckinStatus(
    val checkedInToday: Boolean = false,
    val todayPoints: Int? = null,
    val total: Int = 0,
    val streak: Int = 0,
)

@Serializable
data class ApiCheckinResult(
    val points: Int? = null,
    val balance: Long? = null,
    val day: String? = null,
    val appBonus: Int? = null,
)

@Serializable
data class ApiChatChannel(
    val id: Int,
    val slug: String? = null,
    val name: String? = null,
    val description: String? = null,
    val memberCount: Int? = null,
    val joined: Boolean = false,
    val unreadCount: Int = 0,
    val muted: Boolean = false,
    val mentionCount: Int = 0,
    val excerpt: String? = null,
    val lastKind: String? = null,
    val lastSender: String? = null,
    val lastMessageAt: String? = null,
)

@Serializable
data class ApiChatGroup(
    val id: Int,
    val name: String? = null,
    val memberCount: Int? = null,
    val members: List<String> = emptyList(),
    val owner: String? = null,
    val ownerMe: Boolean = false,
    val unreadCount: Int = 0,
    val muted: Boolean = false,
    val excerpt: String? = null,
    val lastKind: String? = null,
    val lastSender: String? = null,
    val lastMessageAt: String? = null,
)

@Serializable
data class ApiDirect(
    val id: Int,
    val with: String = "",
    val avatar: String? = null,
    val excerpt: String? = null,
    val lastKind: String? = null,
    val lastFromMe: Boolean = false,
    val unreadCount: Int = 0,
    val muted: Boolean = false,
    val lastMessageAt: String? = null,
)

@Serializable
data class ApiChatOverview(
    val channels: List<ApiChatChannel> = emptyList(),
    val groups: List<ApiChatGroup> = emptyList(),
    val directs: List<ApiDirect> = emptyList(),
    val unreadCount: Int = 0,
)

@Serializable
data class ApiChatMessage(
    val id: Int,
    val fromMe: Boolean = false,
    val sender: String = "",
    val avatar: String? = null,
    val html: String = "",
    val createdAt: String? = null,
    val deleted: Boolean = false,
    val event: ApiChatEvent? = null,
    val reply: ApiChatQuote? = null,
)

@Serializable
data class ApiChatPage(
    val messages: List<ApiChatMessage> = emptyList(),
    val nextBefore: Int? = null,
    val conversationId: Int? = null,
    val lastReadId: Int? = null,
    val unreadCount: Int? = null,
)

@Serializable
data class ApiChatQuote(val id: Int = 0, val sender: String? = null, val excerpt: String? = null, val kind: String? = null)

@Serializable
data class ApiChatEvent(val type: String? = null, val name: String? = null)

@Serializable
data class ApiChatSent(val message: ApiChatMessage? = null)

@Serializable
data class ApiTag(
    val id: Int? = null,
    val name: String = "",
    val topicCount: Int? = null,
    val label: String? = null,
    val staffOnly: Boolean = false,
    val description: String? = null,
    val color: String? = null,
)

@Serializable
data class ApiTagList(val tags: List<ApiTag> = emptyList())

@Serializable
data class ApiAuthProvider(val name: String = "", val label: String? = null, val icon: String? = null, val url: String? = null)

@Serializable
data class ApiAuthProviders(val providers: List<ApiAuthProvider> = emptyList())

@Serializable
data class ApiMentionUser(val username: String = "", val name: String? = null, val avatar: String? = null)

@Serializable
data class ApiSearchPost(
    val id: Int = 0,
    val topicId: Int? = null,
    val postNumber: Int? = null,
    val excerpt: String? = null,
    val blurb: String? = null,
    val author: String? = null,
)

@Serializable
data class ApiSearchResults(
    val topics: List<ApiTopicSummary> = emptyList(),
    val posts: List<ApiSearchPost> = emptyList(),
    val users: List<ApiMentionUser> = emptyList(),
    val nodes: List<ApiSearchNode> = emptyList(),
    val hasMore: Boolean? = null,
)

@Serializable
data class ApiSearchNode(
    val slug: String = "",
    val name: String = "",
    val color: String? = null,
    val description: String? = null,
    val memberCount: Int? = null,
    val joined: Boolean = false,
)

@Serializable
data class ApiVoteResult(val upvotes: Int = 0, val downvotes: Int = 0, val viewerVote: Int = 0)

@Serializable
data class ApiCreatedTopic(val topic: ApiIdRef? = null, val post: ApiIdRef? = null, val held: Boolean = false)

@Serializable
data class ApiIdRef(val id: Int = 0, val postNumber: Int? = null, val title: String? = null)

@Serializable
data class ApiCreatedReply(val post: ApiIdRef? = null, val held: Boolean = false)

@Serializable
data class ApiRaw(val raw: String = "")

@Serializable
data class ApiEmoji(val code: String = "", val name: String = "", val url: String = "")

@Serializable
data class ApiEmojiPack(val id: String = "", val name: String = "", val enabled: Boolean = true, val emojis: List<ApiEmoji> = emptyList())

@Serializable
data class ApiEmojiCatalog(val emojis: Map<String, String> = emptyMap(), val packs: List<ApiEmojiPack> = emptyList())

@Serializable
data class ApiPostTranslation(
    val sourceLocale: String = "",
    val sourceName: String = "",
    val locale: String = "",
    val same: Boolean = false,
    val title: String? = null,
    val html: String? = null,
)


@Serializable
data class Device(val deviceModel: String? = null, val platform: String? = null)

@Serializable
data class TitleStyle(val color: String? = null, val effect: String? = null)

@Serializable
data class CaptchaConfig(
    val enabled: Boolean = false,
    val siteKey: String = "",
    val provider: String = "",
    val actions: Map<String, Boolean> = emptyMap(),
    val loginMode: String = "always",
)
