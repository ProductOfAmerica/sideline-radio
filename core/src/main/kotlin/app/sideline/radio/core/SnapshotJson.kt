package app.sideline.radio.core

import app.sideline.radio.data.api.Alternate
import app.sideline.radio.data.api.AlternateSource
import app.sideline.radio.data.api.ContentContext
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.GameLinks
import app.sideline.radio.data.api.GameLocation
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.api.InstantSerializer
import app.sideline.radio.data.api.Link
import app.sideline.radio.data.api.Logo
import app.sideline.radio.data.api.Named
import app.sideline.radio.data.api.ParentContent
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.SourceColors
import app.sideline.radio.data.api.SourceTags
import app.sideline.radio.data.api.Team
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.Phase
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlin.time.Instant

// The snapshot as it is written: a document of its own classes, so that a change to the content API's model changes
// what is kept only where these say so.

/** The version [snapshotText] writes. Raise it with a change an older document does not read with: every snapshot of another version is thrown away. */
internal const val SNAPSHOT_VERSION = 3

// The reified calls, not StoredSnapshot.serializer(): detekt's analysis runs without the serialization compiler
// plugin, so a member the plugin generates is unresolved there and hides this file's types from the type-aware rules.

/** [snapshot] as the document kept on this device. */
fun snapshotText(snapshot: Snapshot): String = Json.encodeToString(StoredSnapshot(snapshot))

/** The snapshot [text] holds, or null when it cannot be read or was written with another version than [SNAPSHOT_VERSION]. */
// Null for every failure: a snapshot read as none only costs the next start its saved list, until today's is answered.
@Suppress("NullForError")
fun snapshotFrom(text: String): Snapshot? = try {
    val document = Json.parseToJsonElement(text)
    val version = ((document as? JsonObject)?.get("version") as? JsonPrimitive)?.intOrNull
    if (version == SNAPSHOT_VERSION) Json.decodeFromJsonElement<StoredSnapshot>(document).snapshot() else null
} catch (_: IllegalArgumentException) {
    // A SerializationException is one: a file cut short, or not this version's shape.
    null
}

@Serializable
private data class StoredSnapshot(
    val version: Int,
    val today: StoredToday? = null,
    val scores: Map<String, StoredTopic> = emptyMap(),
    val starred: List<StoredItem> = emptyList(),
    val widget: StoredWidget = StoredWidget(),
    // Left out of the document while none is followed, as every default is.
    val followedGames: List<StoredItem> = emptyList(),
) {
    constructor(snapshot: Snapshot) : this(
        version = SNAPSHOT_VERSION,
        today = snapshot.today?.let(::StoredToday),
        scores = snapshot.scores.mapValues { (_, last) -> StoredTopic(last) },
        starred = snapshot.starred.map(::StoredItem),
        widget = StoredWidget(snapshot.widget),
        followedGames = snapshot.followedGames.map(::StoredItem),
    )

    fun snapshot(): Snapshot = Snapshot(
        today = today?.kept(),
        scores = scores.mapValues { (_, topic) -> topic.last() },
        starred = starred.map(StoredItem::item),
        widget = widget.kept(),
        followedGames = followedGames.map(StoredItem::item),
    )
}

@Serializable
private data class StoredToday(@Serializable(with = InstantSerializer::class) val savedAt: Instant, val items: List<StoredItem>) {
    constructor(kept: KeptToday) : this(savedAt = kept.savedAt, items = kept.items.map(::StoredItem))

    fun kept(): KeptToday = KeptToday(items = items.map(StoredItem::item), savedAt = savedAt)
}

@Serializable
private data class StoredWidget(@Serializable(with = InstantSerializer::class) val redrawAt: Instant? = null, val drawn: Map<String, StoredTopic> = emptyMap()) {
    constructor(kept: KeptWidget) : this(redrawAt = kept.redrawAt, drawn = kept.drawn.mapValues { (_, last) -> StoredTopic(last) })

    fun kept(): KeptWidget = KeptWidget(redrawAt = redrawAt, drawn = drawn.mapValues { (_, topic) -> topic.last() })
}

// Each class below holds every field of the content API's class it is named after, so that a list reads back as it was answered.

@Serializable
private data class StoredItem(
    val contentUid: String,
    val type: String,
    val parentContentUid: String? = null,
    val title: String? = null,
    @Serializable(with = InstantSerializer::class) val publishDate: Instant,
    @Serializable(with = InstantSerializer::class) val expireDate: Instant? = null,
    val isLive: Boolean = false,
    val playbackFormats: Map<String, String?> = emptyMap(),
    val sources: List<StoredSource> = emptyList(),
    val game: StoredGame? = null,
    val description: String? = null,
    val image: StoredLogo? = null,
    val contexts: List<StoredContext> = emptyList(),
    val alternates: List<StoredAlternate> = emptyList(),
    val totalEpisodes: Int? = null,
    val itunesPodcastId: String? = null,
    val spotifyPodcastLink: String? = null,
    val parentContent: StoredParent? = null,
) {
    constructor(item: ContentItem) : this(
        contentUid = item.contentUid,
        type = item.type,
        parentContentUid = item.parentContentUid,
        title = item.title,
        publishDate = item.publishDate,
        expireDate = item.expireDate,
        isLive = item.isLive,
        playbackFormats = item.playbackFormats,
        sources = item.sources.map(::StoredSource),
        game = item.game?.let(::StoredGame),
        description = item.description,
        image = item.image?.let(::StoredLogo),
        contexts = item.contexts.map(::StoredContext),
        alternates = item.alternates.map(::StoredAlternate),
        totalEpisodes = item.totalEpisodes,
        itunesPodcastId = item.itunesPodcastId,
        spotifyPodcastLink = item.spotifyPodcastLink,
        parentContent = item.parentContent?.let(::StoredParent),
    )

    fun item(): ContentItem = ContentItem(
        contentUid = contentUid,
        type = type,
        parentContentUid = parentContentUid,
        title = title,
        publishDate = publishDate,
        expireDate = expireDate,
        isLive = isLive,
        playbackFormats = playbackFormats,
        sources = sources.map(StoredSource::source),
        game = game?.game(),
        description = description,
        image = image?.logo(),
        contexts = contexts.map(StoredContext::context),
        alternates = alternates.map(StoredAlternate::alternate),
        totalEpisodes = totalEpisodes,
        itunesPodcastId = itunesPodcastId,
        spotifyPodcastLink = spotifyPodcastLink,
        parentContent = parentContent?.parent(),
    )
}

@Serializable
private data class StoredSource(
    val sourceUid: String,
    val name: String,
    val logo: StoredLogo? = null,
    val colors: StoredColors? = null,
    val homePage: String? = null,
    val tags: StoredTags? = null,
    val sportGlobalShortnames: List<String> = emptyList(),
    val globalSchoolId: Int? = null,
) {
    constructor(source: Source) : this(
        sourceUid = source.sourceUid,
        name = source.name,
        logo = source.logo?.let(::StoredLogo),
        colors = source.colors?.let(::StoredColors),
        homePage = source.homePage,
        tags = source.tags?.let(::StoredTags),
        sportGlobalShortnames = source.sportGlobalShortnames,
        globalSchoolId = source.globalSchoolId,
    )

    fun source(): Source = Source(
        sourceUid = sourceUid,
        name = name,
        logo = logo?.logo(),
        colors = colors?.colors(),
        homePage = homePage,
        tags = tags?.tags(),
        sportGlobalShortnames = sportGlobalShortnames,
        globalSchoolId = globalSchoolId,
    )
}

@Serializable
private data class StoredLogo(val url: String? = null) {
    constructor(logo: Logo) : this(logo.url)

    fun logo(): Logo = Logo(url)
}

@Serializable
private data class StoredColors(val primaryBackground: String? = null) {
    constructor(colors: SourceColors) : this(colors.primaryBackground)

    fun colors(): SourceColors = SourceColors(primaryBackground)
}

@Serializable
private data class StoredTags(val isNationalProgramming: Boolean? = null, val isConference: Boolean? = null) {
    constructor(tags: SourceTags) : this(isNationalProgramming = tags.isNationalProgramming, isConference = tags.isConference)

    fun tags(): SourceTags = SourceTags(isNationalProgramming = isNationalProgramming, isConference = isConference)
}

@Serializable
private data class StoredGame(
    val sportGlobalShortname: String? = null,
    val opponent: StoredTeam? = null,
    val school: StoredTeam? = null,
    val result: StoredResult? = null,
    val dateInfo: StoredDateInfo? = null,
    val location: StoredLocation? = null,
    val tv: StoredNamed? = null,
    val tournament: StoredNamed? = null,
    val links: StoredLinks? = null,
) {
    constructor(game: Game) : this(
        sportGlobalShortname = game.sportGlobalShortname,
        opponent = game.opponent?.let(::StoredTeam),
        school = game.school?.let(::StoredTeam),
        result = game.result?.let(::StoredResult),
        dateInfo = game.dateInfo?.let(::StoredDateInfo),
        location = game.location?.let(::StoredLocation),
        tv = game.tv?.let(::StoredNamed),
        tournament = game.tournament?.let(::StoredNamed),
        links = game.links?.let(::StoredLinks),
    )

    fun game(): Game = Game(
        sportGlobalShortname = sportGlobalShortname,
        opponent = opponent?.team(),
        school = school?.team(),
        result = result?.result(),
        dateInfo = dateInfo?.dateInfo(),
        location = location?.location(),
        tv = tv?.named(),
        tournament = tournament?.named(),
        links = links?.links(),
    )
}

@Serializable
private data class StoredTeam(val name: String? = null, val logo: String? = null, val globalId: Int? = null) {
    constructor(team: Team) : this(name = team.name, logo = team.logo, globalId = team.globalId)

    fun team(): Team = Team(name = name, logo = logo, globalId = globalId)
}

@Serializable
private data class StoredResult(val teamScore: String? = null, val opponentScore: String? = null, val status: String? = null) {
    constructor(result: GameResult) : this(teamScore = result.teamScore, opponentScore = result.opponentScore, status = result.status)

    fun result(): GameResult = GameResult(teamScore = teamScore, opponentScore = opponentScore, status = status)
}

@Serializable
private data class StoredDateInfo(
    @Serializable(with = InstantSerializer::class) val startDateTime: Instant? = null,
    val tbd: Boolean = false,
    /** Kept as the content API wrote it, any JSON: DateInfo reads it. */
    val startDate: JsonElement? = null,
    val allDay: Boolean = false,
) {
    constructor(dateInfo: DateInfo) : this(startDateTime = dateInfo.startDateTime, tbd = dateInfo.tbd, startDate = dateInfo.startDate, allDay = dateInfo.allDay)

    fun dateInfo(): DateInfo = DateInfo(startDateTime = startDateTime, tbd = tbd, startDate = startDate, allDay = allDay)
}

@Serializable
private data class StoredLocation(val name: String? = null, val facility: String? = null, val han: String? = null) {
    constructor(location: GameLocation) : this(name = location.name, facility = location.facility, han = location.han)

    fun location(): GameLocation = GameLocation(name = name, facility = facility, han = han)
}

@Serializable
private data class StoredNamed(val name: String? = null) {
    constructor(named: Named) : this(named.name)

    fun named(): Named = Named(name)
}

@Serializable
private data class StoredLinks(val livestats: StoredLink? = null, val video: StoredLink? = null, val boxscore: StoredLink? = null) {
    constructor(links: GameLinks) : this(
        livestats = links.livestats?.let(::StoredLink),
        video = links.video?.let(::StoredLink),
        boxscore = links.boxscore?.let(::StoredLink),
    )

    fun links(): GameLinks = GameLinks(livestats = livestats?.link(), video = video?.link(), boxscore = boxscore?.link())
}

@Serializable
private data class StoredLink(val url: String? = null) {
    constructor(link: Link) : this(link.url)

    fun link(): Link = Link(url)
}

@Serializable
private data class StoredContext(val sportGlobalShortname: String? = null, val conferenceShortname: String? = null) {
    constructor(context: ContentContext) : this(sportGlobalShortname = context.sportGlobalShortname, conferenceShortname = context.conferenceShortname)

    fun context(): ContentContext = ContentContext(sportGlobalShortname = sportGlobalShortname, conferenceShortname = conferenceShortname)
}

@Serializable
private data class StoredAlternate(
    val contentUid: String? = null,
    val title: String? = null,
    @Serializable(with = InstantSerializer::class) val publishDate: Instant? = null,
    @Serializable(with = InstantSerializer::class) val expireDate: Instant? = null,
    val isLive: Boolean? = null,
    val playbackFormats: Map<String, String?> = emptyMap(),
    val sources: List<StoredAlternateSource> = emptyList(),
) {
    constructor(alternate: Alternate) : this(
        contentUid = alternate.contentUid,
        title = alternate.title,
        publishDate = alternate.publishDate,
        expireDate = alternate.expireDate,
        isLive = alternate.isLive,
        playbackFormats = alternate.playbackFormats,
        sources = alternate.sources.map(::StoredAlternateSource),
    )

    fun alternate(): Alternate = Alternate(
        contentUid = contentUid,
        title = title,
        publishDate = publishDate,
        expireDate = expireDate,
        isLive = isLive,
        playbackFormats = playbackFormats,
        sources = sources.map(StoredAlternateSource::source),
    )
}

@Serializable
private data class StoredAlternateSource(
    val sourceUid: String? = null,
    val name: String? = null,
    val logo: StoredLogo? = null,
    val colors: StoredColors? = null,
    val globalSchoolId: Int? = null,
) {
    constructor(source: AlternateSource) : this(
        sourceUid = source.sourceUid,
        name = source.name,
        logo = source.logo?.let(::StoredLogo),
        colors = source.colors?.let(::StoredColors),
        globalSchoolId = source.globalSchoolId,
    )

    fun source(): AlternateSource = AlternateSource(sourceUid = sourceUid, name = name, logo = logo?.logo(), colors = colors?.colors(), globalSchoolId = globalSchoolId)
}

@Serializable
private data class StoredParent(val title: String? = null, val image: StoredLogo? = null) {
    constructor(parent: ParentContent) : this(title = parent.title, image = parent.image?.let(::StoredLogo))

    fun parent(): ParentContent = ParentContent(title = title, image = image?.logo())
}

// The last scores: each holds every field of the live scores' class it is named after.

@Serializable
private data class StoredTopic(@Serializable(with = InstantSerializer::class) val at: Instant, val events: List<StoredFeedEvent>) {
    constructor(last: LastSeen) : this(at = last.at, events = last.events.map(::StoredFeedEvent))

    fun last(): LastSeen = LastSeen(events = events.map(StoredFeedEvent::event), at = at)
}

@Serializable
private data class StoredFeedEvent(
    val uid: String,
    @Serializable(with = InstantSerializer::class) val start: Instant,
    val phase: StoredPhase,
    val shortDetail: String,
    val teams: List<StoredFeedTeam>,
) {
    constructor(event: FeedEvent) : this(
        uid = event.uid,
        start = event.start,
        phase = StoredPhase.of(event.phase),
        shortDetail = event.shortDetail,
        teams = event.teams.map(::StoredFeedTeam),
    )

    fun event(): FeedEvent = FeedEvent(uid = uid, start = start, phase = phase.phase(), shortDetail = shortDetail, teams = teams.map(StoredFeedTeam::team))
}

@Serializable
private enum class StoredPhase {
    Pre,
    In,
    Post,
    ;

    fun phase(): Phase = when (this) {
        Pre -> Phase.Pre
        In -> Phase.In
        Post -> Phase.Post
    }

    companion object {
        fun of(phase: Phase): StoredPhase = when (phase) {
            Phase.Pre -> Pre
            Phase.In -> In
            Phase.Post -> Post
        }
    }
}

@Serializable
private data class StoredFeedTeam(val id: String, val location: String, val shortDisplayName: String, val abbreviation: String, val score: String) {
    constructor(team: FeedTeam) : this(
        id = team.id,
        location = team.location,
        shortDisplayName = team.shortDisplayName,
        abbreviation = team.abbreviation,
        score = team.score,
    )

    fun team(): FeedTeam = FeedTeam(id = id, location = location, shortDisplayName = shortDisplayName, abbreviation = abbreviation, score = score)
}
