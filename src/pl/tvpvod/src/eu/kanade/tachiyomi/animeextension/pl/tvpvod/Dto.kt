package eu.kanade.tachiyomi.animeextension.pl.tvpvod

import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Track
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val formatter = SimpleDateFormat(
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    Locale.ROOT,
)

private val polishFormatter = SimpleDateFormat(
    "d MMMM yyyy",
    Locale.forLanguageTag("pl-PL"),
)

/** Reformats a date string for display. */
private val date = { value: String? ->
    formatter.tryParse(value).let { polishFormatter.format(Date(it)) }
}

private fun List<ImageData>?.firstUrl(): String? = this?.firstOrNull()?.url?.let {
    if (it.startsWith("//")) "https:$it" else it
}

enum class Type {
    /** Standalone movies */
    VOD,

    /** Series */
    SERIAL,

    /** Includes both VOD and SERIAL. used in search */
    VOD_SERIAL,
    BANNER,
    SECTION,
    EPISODE,
}

@Serializable
class SearchResponse(
    val items: List<VodItem>,
)

/** Representation of an entry used in listings */
@Serializable
class VodItem(
    val id: Int,
//    val externalUid: String,
    val title: String,
    val lead: String?,
//    val rating: Int,
    val type: Type,
//    val uhd: Boolean,
//    val since: String?,
//    val till: String?,
    val images: Images,
//    val mainCategory: Category?,
//    val categories: List<Category>? = emptyList(),
    val genres: List<Genre>? = emptyList(),
//    val tags: List<String>,
//    val platforms: List<Platform>,
//    val displaySchedules: List<DisplaySchedule>,
//    val webUrl: String,
//    val showPlayerRecommendations: Boolean,
//    val hidden: Boolean,
//    val payable: Boolean?,
//    val year: Int?,
//    val originalTitle: String?,
//    val hd: Boolean?,
//    val showRecommendations: Boolean,
//    val websiteId: String,
//    val slug: String,
) {
    fun toSAnime() = SAnime.create().apply {
        val isSerial = type == Type.SERIAL
        url = if (isSerial) {
            "serials/$id"
        } else {
            "$id"
        }
        title = this@VodItem.title
        thumbnail_url = images.cover
        description = lead
        genre = this@VodItem.genres?.joinToString { it.name }
        status = if (isSerial) SAnime.UNKNOWN else SAnime.COMPLETED
        fetch_type = if (isSerial) FetchType.Seasons else FetchType.Episodes
        background_url = images.background
    }
}

@Serializable
class VodDetails(
//    @SerialName("type_") val typeUnderscored: String,
    val id: Int,
//    val externalUid: String,
    val title: String,
    val lead: String,
    val description: String,
//    val rating: Int?,
    val type: Type,
//    val uhd: Boolean,
//    val geoipManualLock: Boolean,
    val since: String,
    val till: String,
    val images: Images,
//    val mainCategory: Category,
    val genres: List<Genre>,
//    val tags: List<>,
//    val platforms: List<Platform>,
//    val displaySchedules: List<DisplaySchedule>,
//    val webUrl: String,
    val trailer: Boolean,
//    val titleImages: Images?,
//    val externalLink: Map<String, Any>?, // empty object
//    val showPlayerRecommendations: Boolean,
//    val artworks: Images?,
    val payable: Boolean,
//    val paymentSchedules: List<PaymentSchedule>,
//    val year: Int,
//    val ratingEmbedded: Boolean,
//    val hd: Boolean,
//    val showRecommendations: Boolean,
//    val provider: Provider?,
//    val gallery: Map<String, Any>?, // empty object
//    val subtitles: List<Any>,
//    val audioTracks: List<Any>,
//    val countries: List<Country>,
//    val websiteId: String,
//    val showSeasonNumber: Boolean,
//    val showEpisodeNumber: Boolean,
//    val sortType: String,
//    val slug: String,
) {
    fun toSAnime() = SAnime.create().apply {
        val isSerial = type == Type.SERIAL
        url = if (isSerial) {
            "serials/$id"
        } else {
            "$id"
        }
        title = this@VodDetails.title
        genre = this@VodDetails.genres.joinToString { it.name }
        description = listOfNotNull(
            lead.ifBlank { null },
            htmlToMarkdown(this@VodDetails.description),
        ).joinToString("\n\n---\n\n")
        thumbnail_url = images.cover
        status = if (isSerial) SAnime.UNKNOWN else SAnime.COMPLETED
        fetch_type = if (isSerial) FetchType.Seasons else FetchType.Episodes
        background_url = images.background
        initialized = true
    }

    fun toSEpisode() = SEpisode.create().apply {
        url = id.toString()
        name = title
        date_upload = formatter.tryParse(since)
        scanlator = "💰".takeIf { payable }
        preview_url = images.background
        summary = "Emitowany: ${date(since)} – ${date(till)}"
    }
}

typealias SeasonsResponse = List<SeasonItem>

@Serializable
class SeasonItem(
    val id: Int,
//    val externalUid: String? = null,
    val title: String,
//    val type: String,
//    val payable: Boolean = false,
//    val paymentSchedules: List<PaymentSchedule> = emptyList(),
    val number: Int,
//    val display: String? = null,
) {
    /**
     * Converts this season item into an [SAnime].
     * Preserves the parent anime's metadata.
     * Expected formats of [SAnime.url]:
     * - `$id`
     * - `serials/$id`
     * - `serials/$id/seasons/$seasonId`
     */
    fun toSAnime(anime: SAnime) = SAnime.create().apply {
        /** URL fragment identifying the entry and its type. */
        val idPath = anime.url
        url = if ("/seasons/" in idPath) idPath else "$idPath/seasons/$id"
        title = "${anime.title}: ${this@SeasonItem.title}"
        fetch_type = FetchType.Episodes
        season_number = number.toDouble()
        // Parent metadata
        thumbnail_url = anime.thumbnail_url
        description = anime.description
        genre = anime.genre
        status = anime.status
        background_url = anime.background_url
    }
}

@Serializable
class SeasonDetails(
    val id: Int,
//    val externalUid: String? = null,
    val title: String,
//    val type: String,
    val images: Images,
//    val payable: Boolean = false,
//    val paymentSchedules: List<PaymentSchedule> = emptyList(),
    val number: Int,
) {
    /**
     * Converts this season item into an [SAnime].
     * Preserves the parent anime's metadata.
     * Expected formats of [SAnime.url]:
     * - `$id`
     * - `serials/$id`
     * - `serials/$id/seasons/$seasonId`
     */
    fun toSAnime(anime: SAnime) = SAnime.create().apply {
        /** URL fragment identifying the entry and its type. */
        val idPath = anime.url
        url = if ("/seasons/" in idPath) idPath else "$idPath/seasons/$id"
        title = anime.title.ifBlank { this@SeasonDetails.title }
        fetch_type = FetchType.Episodes
        season_number = number.toDouble()
        thumbnail_url = images.cover
        initialized = true
        // Parent metadata
        description = anime.description
        genre = anime.genre
        status = anime.status
    }
}

typealias EpisodesResponse = List<EpisodeItem>

@Serializable
class EpisodeItem(
    val id: Int,
//    val externalUid: String? = null,
    val number: Int? = null,
    val title: String,
//    val lead: String? = null,
//    val rating: Int? = null,
//    val type: String,
    val since: String? = null,
    val till: String? = null,
//    val year: Int? = null,
//    val duration: Int? = null, // seconds
//    val hd: Boolean = false,
//    val uhd: Boolean = false,
    val payable: Boolean = false,
    val payableSince: String? = null,
    val payableTill: String? = null,
//    val paymentSchedules: List<PaymentSchedule>?,
//    val hidden: Boolean = false,
//    val ratingEmbedded: Boolean? = null,
//    val showRecommendations: Boolean? = null,
//    val showPlayerRecommendations: Boolean? = null,
    val images: Images? = null,
//    val genres: List<Genre>? = null,
//    val categories: List<Category>? = null,
//    val platforms: List<Platform>? = null,
//    val displaySchedules: List<DisplaySchedule>? = null,
//    val webUrl: String,
//    val websiteId: String? = null,
//    val slug: String,
    val loginRequired: Boolean,
//    val season: SeasonItem,
) {
    fun toSEpisode() = SEpisode.create().apply {
        url = id.toString()
        name = title
        episode_number = number?.toFloat() ?: -1f
        date_upload = formatter.tryParse(since)
        scanlator = listOfNotNull(
            "🔒".takeIf { loginRequired },
            "💰".takeIf { payable },
        ).joinToString(" • ")
        preview_url = images?.background
        summary = listOfNotNull(
            "Emitowany: ${date(since)} – ${date(till)}",
            "Płatny: ${date(payableSince)} – ${date(payableTill)}".takeIf { payable },
        ).joinToString("\n")
    }
}

@Serializable
class VideoSourcesResponse(
    val sources: VideoSources,
    val subtitles: List<Subtitles>? = null,
//    val stripe: Stripe? = null,
//    val externalVideo: ExternalVideo? = null,
)

@Serializable
class VideoSources(
    @SerialName("DASH") val dash: List<VideoSource>? = null,
    @SerialName("HLS") val hls: List<VideoSource>? = null,
    /** Used for trailers */
    @SerialName("MP4") val mp4: List<VideoSource>? = null,
)

@Serializable
class VideoSource(
    val src: String,
)

@Serializable
class Subtitles(
    val url: String,
    val language: String,
//    val isoCode: String,
) {
    fun toTrack() = Track(
        url = this@Subtitles.url,
        lang = language,
    )
}

@Serializable
class Images(
    @SerialName("16x9") val horizontal: List<ImageData>?,
    @SerialName("3x4") val vertical: List<ImageData>?,
) {
    val cover: String? get() = vertical.firstUrl() ?: horizontal.firstUrl()
    val background: String? get() = horizontal.firstUrl()
}

@Serializable
class ImageData(
    val url: String,
//    val source: String,
//    val templateUrl: String
//    val alt: String? = null // alternative text
)

// //

// @Serializable
// class Category(
//    val id: Int,
//    val externalUid: String? = null,
//    val name: String,
//    val seoNameSingular: String? = null,
//    val key: String? = null,
//    val rank: Int? = null,
//    val slug: String? = null,
//    val active: Boolean? = null,
//    val type: String,
//    val hideAdvertisementPopup: Boolean? = null
// )

@Serializable
class Genre(
//    val id: Int,
//    val key: String,
    val name: String,
)

// @Serializable
// class Platform(
//    val name: String,
// )

// @Serializable
// class DisplaySchedule(
//    val since: String,
//    val till: String,
//    val type: String,
//    val platforms: List<Platform>?,
// )

// @Serializable
// class Provider(
//    val id: Int,
//    val key: String,
//    val name: String,
// )

// @Serializable
// class Country(
//    val id: Int,
//    val key: String,
//    val name: String,
// )

// @Serializable
// class PaymentSchedule(
//    val since: String? = null,
//    val till: String? = null,
//    val type: String? = null,
//    val prices: Map<String, Int>? = null,
// )

// @Serializable
// class Stripe(
//    val id: Int,
//    val url: String,
//    val interval: Int,
//    val count: Int,
//    val width: Int,
//    val height: Int,
// )

// @Serializable
// class ExternalVideo(
//    val externalUid: String,
// )

typealias HomepageResponse = List<Section>

@Serializable
class Section(
    val id: Int,
    val title: String,
    val elements: List<Element>,
)

@Serializable
class Element(
    val item: VodItem,
)
