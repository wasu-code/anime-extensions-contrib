package eu.kanade.tachiyomi.animeextension.pl.tvpvod

import aniyomi.lib.playlistutils.PlaylistUtils
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Hoster.Companion.toHosterList
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.GET
import keiyoushi.annotation.Source
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.Json
import okhttp3.Request
import okhttp3.Response
import uy.kohesive.injekt.injectLazy
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.getValue

@Source
abstract class TvpVod : AnimeHttpSource() {
    override val supportsLatest = false

    private val json: Json by injectLazy()

    val formatter = SimpleDateFormat(
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        Locale.ROOT,
    )

    override fun popularAnimeRequest(page: Int): Request = GET("$baseUrl/api/products/sections/main?elementsLimit=30&lang=PL&platform=BROWSER&firstResult=3")

    override fun popularAnimeParse(response: Response): AnimesPage {
        val sections = response.parseAs<HomepageResponse>()
        val items: List<SAnime> = sections
            .filter { it.title.startsWith("ZA DARMO |") } // all sections with free content
            .flatMap { it.elements } // get all their elements
            .map { it.item } // get all VodItems
            .filter { it.type in listOf(Type.SERIAL, Type.VOD) } // filter only supported types
            .map {
                // convert to SAnime
                SAnime.create().apply {
                    url = it.webUrl
                    title = it.title
                    thumbnail_url = "https:" + (
                        it.images.vertical?.first()?.url
                            ?: it.images.horizontal?.first()?.url
                        )
                    description = it.lead
                }
            }

        return AnimesPage(items, false)
    }

    override fun searchAnimeRequest(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): Request {
        // TODO: SERIAL or VOD from filters
        val target = Type.VOD_SERIAL
        return GET("$baseUrl/api/products/vods/search/$target?lang=PL&platform=BROWSER&keyword=$query")
    }

    override fun searchAnimeParse(response: Response): AnimesPage {
        val items = response.parseAs<SearchResponse>().items.map {
            SAnime.create().apply {
                url = it.webUrl
                title = it.title
                thumbnail_url = "https:" + (
                    it.images.vertical?.first()?.url
                        ?: it.images.horizontal?.first()?.url
                    )
                genre = it.genres?.joinToString { it.name }
                status = when (it.type) {
                    Type.SERIAL -> SAnime.ONGOING
                    Type.VOD -> SAnime.COMPLETED
                    else -> SAnime.UNKNOWN
                }
                description = it.lead
            }
        }
        return AnimesPage(items, false)
    }

    override fun animeDetailsRequest(anime: SAnime): Request {
        val id = anime.url.substringAfterLast(",")
        val idPath = when (anime.status) {
            SAnime.COMPLETED -> id // series
            SAnime.ONGOING -> "serials/$id" // standalone VOD
            else -> id
        }
        return GET("$baseUrl/api/products/vods/$idPath?lang=PL&platform=BROWSER")
    }

    override fun animeDetailsParse(response: Response): SAnime {
        val details = response.parseAs<VodDetails>()
        return SAnime.create().apply {
            url = details.webUrl
            title = details.title
            genre = details.genres.joinToString { it.name }
            description = listOfNotNull(
                details.lead.ifBlank { null },
                htmlToMarkdown(details.description),
            ).joinToString("\n\n---\n\n")
            thumbnail_url = "https:" + (
                details.images.vertical?.first()?.url
                    ?: details.images.horizontal?.first()?.url
                )
            status = when (details.type) {
                Type.SERIAL -> SAnime.ONGOING
                Type.VOD -> SAnime.COMPLETED
                else -> SAnime.UNKNOWN
            }
        }
    }

    override fun getAnimeUrl(anime: SAnime): String = anime.url

    override suspend fun getEpisodeList(anime: SAnime): List<SEpisode> {
        val id = anime.url.substringAfterLast(",")

        // todo inslude ttrailer
        // $baseUrl/api/products/1789686/videos/playlist?&videoType=TRAILER&lang=PL&platform=BROWSER

        // Movies
        if (anime.status == SAnime.COMPLETED) {
            // TODO movie metadata
            // $baseUrl/api/products/vods/273997?lang=PL&platform=BROWSER
            return listOf(
                SEpisode.create().apply {
                    url = anime.url
                    name = "Film"
                },
            )
        }

        // Series
        val seasons = network.client.newCall(
            GET("$baseUrl/api/products/vods/serials/$id/seasons?lang=PL&platform=BROWSER"),
        ).execute().parseAs<SeasonsResponse>() // or as VodResponse

        val episodes = mutableListOf<EpisodeItem>()
        seasons.forEach { season ->
            val items = network.client.newCall(
                GET("$baseUrl/api/products/vods/serials/$id/seasons/${season.id}/episodes?lang=PL&platform=BROWSER"),
            ).execute().parseAs<EpisodesResponse>()
            episodes.addAll(items)
        }

        return episodes.map {
            SEpisode.create().apply {
                url = it.webUrl
                name = (if (seasons.size > 1) "S${it.season.number} " else "") + it.title
                episode_number = it.number?.toFloat() ?: 0f
                date_upload = formatter.tryParse(it.since)
                scanlator = when {
                    it.loginRequired -> "🔒"
                    it.payable -> "Emitowane do ${it.payableTill} | 💰 ${it.paymentSchedules?.first()?.prices?.entries?.map { it.key + " " + it.value } }"
                    else -> "Emitowane do ${it.till} | \uD83C\uDD93"
                }
            }
        }.reversed() // sort based on default order (useful when all dates are the same)
            .sortedByDescending { it.date_upload } // sort by date
    }

    override fun episodeListParse(response: Response): List<SEpisode> = throw UnsupportedOperationException("Not Used")
    override fun seasonListParse(response: Response): List<SAnime> = throw UnsupportedOperationException("Not Used") // TODO

    override fun getEpisodeUrl(episode: SEpisode): String = episode.url

    override suspend fun getHosterList(episode: SEpisode): List<Hoster> {
        val id = episode.url.substringAfterLast(",")
        val request = GET("$baseUrl/api/products/$id/videos/playlist?videoType=MOVIE&lang=PL&platform=BROWSER")
        val response = network.client.newCall(request).execute()

        // When response status is not OK
        if (response.code / 100 != 2) {
            val code = response.parseAs<ErrorResponse>().code
            when (code) {
                "ITEM_NOT_PAID" -> throw Error("Nieopłacone")
                else -> return emptyList()
            }
        }

        val sources = response.parseAs<VideoSourcesResponse>().sources
        val hls = sources.hls?.first()
        val dash = sources.dash?.first()

        return (
            PlaylistUtils(client, headers).extractFromHls(
                playlistUrl = hls?.src ?: "",
                masterHeaders = headers,
                videoHeaders = headers,
                videoNameGen = { "${it}p HLS" },
            ) + Video(videoUrl = dash?.src ?: "", videoTitle = "default DASH")
            ).reversed().toHosterList()
    }

    override fun hosterListParse(response: Response): List<Hoster> {
        TODO("Not yet implemented")
    }

    override fun latestUpdatesParse(response: Response): AnimesPage {
        TODO("Not yet implemented")
    }

    override fun latestUpdatesRequest(page: Int): Request {
        TODO("Not yet implemented")
    }

    // recommendations
//    $baseUrl/api/products/vods/273839/sections?lang=PL&platform=BROWSER
//    $baseUrl/api/products/sections/399848/recommendations?contextId=273839&lang=PL&platform=BROWSER&elementsLimit=30&userExternalUid=1e01e4e8-c65b-4854-8718-8c741c7db4ee
}
