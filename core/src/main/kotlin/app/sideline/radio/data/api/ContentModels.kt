package app.sideline.radio.data.api

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

private const val SHORT_RGB_DIGITS = 3
private const val RGB_DIGITS = 6
private const val ARGB_DIGITS = 8

/** Full alpha, for a colour written without one. */
private const val OPAQUE = 0xFF000000L

/**
 * The instants that toLocalDateTime can convert in every zone. [Instant.parse] reads years up to 1,000,000,000 either
 * way, and LocalDateTime ends a year before that. This ends one more year before, as a zone's offset moves an instant
 * by hours.
 */
private val DATEABLE = Instant.parse("-999999998-01-01T00:00:00Z")..Instant.parse("+999999998-12-31T23:59:59Z")

// Only the fields the app reads.

@Serializable
data class ContentItem(
    val contentUid: String,
    /** A [ContentType.wire], kept as the API sends it. */
    val type: String,
    /** The show an episode belongs to. */
    val parentContentUid: String? = null,
    val title: String? = null,
    /** When a live broadcast's window opens and it can be played: often before its game starts ([DateInfo.startDateTime]). */
    @Serializable(with = DateableInstantSerializer::class) val publishDate: Instant,
    /** Scheduled end of a live broadcast. */
    @Serializable(with = DateableInstantSerializer::class) val expireDate: Instant? = null,
    /** True for broadcasts on air or scheduled; false for replays and podcast episodes. */
    val isLive: Boolean = false,
    val playbackFormats: Map<String, String?> = emptyMap(),
    val sources: List<Source> = emptyList(),
    val game: Game? = null,
    // Podcast shows and episodes.
    /** HTML or plain text. */
    val description: String? = null,
    /** Square artwork. The same `{ url }` shape as a source logo. */
    val image: Logo? = null,
    // The redesign. Types in the block at the end of this file.
    /** The sport and conference the broadcast is filed under: one entry, or one per sport of a doubleheader. */
    val contexts: List<ContentContext> = emptyList(),
    /** The broadcasts linked to this one as the same game, this one among them. Empty when none is linked. */
    val alternates: List<Alternate> = emptyList(),
    /** A podcast show's number of episodes. */
    val totalEpisodes: Int? = null,
    /** A podcast show's Apple Podcasts id: see [appleLink]. */
    val itunesPodcastId: String? = null,
    val spotifyPodcastLink: String? = null,
    // Search (2026-12-06).
    /** An episode's show, sent whole when asked with includeParentContent=1, as a search is. */
    val parentContent: ParentContent? = null,
)

/** A kind of item, as an item's type and a request's "type" parameter name it ([wire]). */
enum class ContentType(val wire: String) {
    /** A broadcast: live, scheduled or a replay. */
    Broadcast("av"),

    /** A podcast show. */
    Podcast("podcast"),

    /** One episode of a podcast show. */
    PodcastEpisode("podcast-episode"),
}

@Serializable
data class Source(
    val sourceUid: String,
    val name: String,
    val logo: Logo? = null,
    val colors: SourceColors? = null,
    // The redesign.
    /** The school's website, "https://dartmouthsports.com". */
    val homePage: String? = null,
    val tags: SourceTags? = null,
    /** The sports it has audio for, with "general" among them for most. Only the school list sends these. */
    val sportGlobalShortnames: List<String> = emptyList(),
    // A logo for a source with none (2026-12-06).
    /** Its school's id: a game's [Team.globalId] for the same school. Two sources can share one (Kansas's two). */
    val globalSchoolId: Int? = null,
)

@Serializable
data class Logo(val url: String? = null)

@Serializable
data class SourceColors(val primaryBackground: String? = null)

/**
 * A color as one ARGB int, as [parseHexColor] reads the API's. The listening history and a saved route keep it as
 * that int.
 */
@Serializable
@JvmInline
value class ArgbColor(val argb: Int)

/** [SourceColors.primaryBackground] as an opaque color, or null when missing or unreadable. */
fun SourceColors?.primaryBackgroundColor(): ArgbColor? = parseHexColor(this?.primaryBackground)

/** Parses `#RRGGBB`, `#RGB`, or `#AARRGGBB` (with or without leading `#`) into an [ArgbColor]. */
fun parseHexColor(hex: String?): ArgbColor? {
    val clean = hex?.trim()?.removePrefix("#")?.takeIf { it.isNotEmpty() } ?: return null
    // #RGB is #RRGGBB with each digit written once: https://www.w3.org/TR/css-color-4/#hex-notation
    val digits = if (clean.length == SHORT_RGB_DIGITS) clean.map { "$it$it" }.joinToString("") else clean
    val value = digits.toLongOrNull(radix = 16)
    val argb = when {
        value == null -> null
        digits.length == RGB_DIGITS -> (OPAQUE or value).toInt()
        digits.length == ARGB_DIGITS -> value.toInt()
        else -> null
    }
    return argb?.let(::ArgbColor)
}

@Serializable
data class Game(
    val sportGlobalShortname: String? = null,
    val opponent: Team? = null,
    val school: Team? = null,
    val result: GameResult? = null,
    val dateInfo: DateInfo? = null,
    // The redesign.
    val location: GameLocation? = null,
    /** Its name is blank when the game is on no channel (220 of 596 on 2026-12-05). */
    val tv: Named? = null,
    /** Its name is blank when the game is in no tournament (515 of 596 on 2026-12-05). */
    val tournament: Named? = null,
    val links: GameLinks? = null,
)

@Serializable
data class Team(
    val name: String? = null,
    val logo: String? = null,
    // A logo for a source with none (2026-12-06).
    /** The school's id, as a source's [Source.globalSchoolId]. Null for a few opponents. */
    val globalId: Int? = null,
)

/** [status] is "W" or "L" once the game is over, posted with both scores, and null before: see isOver in MatchupFromApi.kt. */
@Serializable
data class GameResult(val teamScore: String? = null, val opponentScore: String? = null, val status: String? = null)

/** Whether the broadcast's scheduled end ([ContentItem.expireDate]) is at or before [now]. One with no end has not ended. */
fun ContentItem.hasEnded(now: Instant): Boolean = expireDate?.let { expires -> expires <= now } == true

/**
 * Whether this broadcast's window holds its game's [start]: false for a live show linked to the game, whose window
 * opens after it or ends before it. True when that cannot be told: a replay, or a game with no clock time.
 */
internal fun ContentItem.carriesGameAt(start: Instant?): Boolean {
    if (!isLive || start == null) return true
    val opensBefore = publishDate <= start
    val endsAfter = expireDate == null || expireDate > start
    return opensBefore && endsAfter
}

/** The stream to play, in the order the official app prefers. Null when nothing is playable. */
fun ContentItem.streamUrl(): String? = preferredStream(playbackFormats)

/** The API writes times as ISO 8601 in UTC, for example "2026-12-04T21:30:00.000Z". */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return try {
            Instant.parse(text)
        } catch (cause: IllegalArgumentException) {
            throw SerializationException("Not an ISO 8601 instant: $text", cause)
        }
    }

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
}

/**
 * As [InstantSerializer], for the times of a broadcast, which are shown as dates: one no date can hold is read as the
 * nearest that every zone has a date for, so that it fails neither the conversion nor the list or snapshot it is in.
 * A time that is only compared is [InstantSerializer]'s, which reads back any instant as it was written.
 */
object DateableInstantSerializer : KSerializer<Instant> by InstantSerializer {
    override fun deserialize(decoder: Decoder): Instant = InstantSerializer.deserialize(decoder).coerceIn(DATEABLE)
}

/**
 * The game's own start. A live broadcast opens (publishDate) before it, up to five hours before on
 * 2026-12-05; a replay's publishDate is when the archive was made, hours after it.
 */
@Serializable
data class DateInfo(
    @Serializable(with = DateableInstantSerializer::class) val startDateTime: Instant? = null,
    /** True while the game's time is to be decided: [startDateTime] is then null. */
    val tbd: Boolean = false,
    /**
     * The game's calendar date as the API writes it, read with [date]. Any JSON, so that one odd
     * value cannot fail a list of hundreds. Null for some games with a time (33 of 128 on 2026-12-05).
     */
    val startDate: JsonElement? = null,
    /** An event that runs all day: two wrestling events on 2026-12-05, with [startDateTime] null and [tbd] false. */
    val allDay: Boolean = false,
) {
    /**
     * [startDate] as a calendar date: "2026-12-05T00:00:00.000Z" is 5 December, though that instant
     * is the evening of the 4th in America. Every one seen was at midnight UTC; one with a time is
     * read by its UTC date, which a local midnight anywhere in the Americas keeps. Null when missing,
     * not an ISO 8601 instant in a string, or in a year no date can hold.
     */
    // Null rather than a failure: a game with no usable date is placed on the day its broadcast opens (StatusFacts.at), and the parse failure says nothing more.
    @Suppress("NullForError", "SwallowedException")
    val date: LocalDate?
        get() = (startDate as? JsonPrimitive)?.takeIf { it.isString }?.let { text ->
            try {
                Instant.parse(text.content).takeIf { instant -> instant in DATEABLE }?.toLocalDateTime(TimeZone.UTC)?.date
            } catch (_: IllegalArgumentException) {
                null
            }
        }
}

// The days after today: Live's "next 7 days" list and the reminders' saved schedule.

/** The broadcasts of a stretch of days, as far as one response reaches. */
data class Scheduled(
    /** In the order they open (publishDate), not the order their games start. */
    val items: List<ContentItem>,
    /** Null when [items] holds the whole stretch. Otherwise it holds every broadcast that opens before this, and none from this on. */
    val listedUntil: Instant?,
)

// The redesign (2026-12-05). Every field may be missing, and every field holding one value may be
// null, so that one odd record cannot fail a list; the API sends null for a boolean in places
// (isLive in a podcast's contexts). A null list was never seen.

/** What the API files a broadcast under. [conferenceShortname] is cut to ten characters ("mid-americ"), as the API's own conference list keys it. */
@Serializable
data class ContentContext(val sportGlobalShortname: String? = null, val conferenceShortname: String? = null)

/**
 * Another broadcast of the same game, by another crew (or another program of the same school, a
 * Spanish call or a tailgate show). It carries no game of its own. Kept to what a crew switch
 * needs, as it is kept in the core's snapshot (snapshot.json).
 * One without an id or an opening is left out where crews are made.
 */
@Serializable
data class Alternate(
    val contentUid: String? = null,
    /** Named when another linked broadcast is by the same school. */
    val title: String? = null,
    @Serializable(with = DateableInstantSerializer::class) val publishDate: Instant? = null,
    @Serializable(with = DateableInstantSerializer::class) val expireDate: Instant? = null,
    val isLive: Boolean? = null,
    val playbackFormats: Map<String, String?> = emptyMap(),
    val sources: List<AlternateSource> = emptyList(),
)

/** As [Source], with only what a crew shows and the [globalSchoolId] its star is matched to a team by. */
@Serializable
data class AlternateSource(val sourceUid: String? = null, val name: String? = null, val logo: Logo? = null, val colors: SourceColors? = null, val globalSchoolId: Int? = null)

/** As [ContentItem.streamUrl]. */
fun Alternate.streamUrl(): String? = preferredStream(playbackFormats)

/** Four sources are national programming, one is a conference's network; the rest are tagged as schools (2026-12-05). */
@Serializable
data class SourceTags(val isNationalProgramming: Boolean? = null, val isConference: Boolean? = null)

/** [name] is the city ("Statesboro, GA"), [facility] the venue; [han] is "H", "A" or "N": home, away or neutral for the school. */
@Serializable
data class GameLocation(val name: String? = null, val facility: String? = null, val han: String? = null)

@Serializable
data class Named(val name: String? = null)

/** Web pages about a game. [video] is where to watch it. A box score is posted once the game is over. */
@Serializable
data class GameLinks(val livestats: Link? = null, val video: Link? = null, val boxscore: Link? = null)

@Serializable
data class Link(val url: String? = null)

/** A show's Apple Podcasts page, made from its id as the official app makes it (assets/public/3569.58ccb2ed811ffb3e.js, getPodcastLinks). */
val ContentItem.appleLink: String? get() = itunesPodcastId?.takeIf { it.isNotBlank() }?.let { "https://podcasts.apple.com/podcast/id$it" }

// Search (2026-12-06).

/**
 * [ContentItem.parentContent]: the show's title, which names an episode's show in search results, and its
 * artwork, which stands in for an episode's own when it has none (every one of the 50 in the search saved on 2026-12-05 carried it).
 */
@Serializable
data class ParentContent(val title: String? = null, val image: Logo? = null)

private fun preferredStream(playbackFormats: Map<String, String?>): String? = listOf("HLSDVR", "MobileH264", "mp3").firstNotNullOfOrNull { key ->
    playbackFormats[key]?.takeIf { url -> url.startsWith("http") }
}
