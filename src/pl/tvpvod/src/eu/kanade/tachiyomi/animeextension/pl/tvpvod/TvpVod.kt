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
import eu.kanade.tachiyomi.network.get
import keiyoushi.annotation.Source
import keiyoushi.utils.parseAs
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Locale

val formatter = SimpleDateFormat(
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    Locale.ROOT,
)

@Source
abstract class TvpVod : AnimeHttpSource() {
    override val supportsLatest = false
    val apiBase = "$baseUrl/api/products"

    override fun popularAnimeRequest(page: Int): Request = GET("$apiBase/sections/main?elementsLimit=30&lang=PL&platform=BROWSER&firstResult=3")

    override fun popularAnimeParse(response: Response): AnimesPage {
        val sections = response.parseAs<HomepageResponse>()
        val items: List<SAnime> = sections
            .asSequence()
            .filter { it.title.startsWith("ZA DARMO |") } // all sections with free content
            .flatMap { it.elements } // get all their elements
            .map { it.item } // get all VodItems
            .filter { it.type in listOf(Type.SERIAL, Type.VOD) } // filter only supported types
            .map { it.toSAnime() }
            .toList()

        return AnimesPage(items, false)
    }

    override fun searchAnimeRequest(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): Request {
        // TODO: SERIAL or VOD from filters
        val target = Type.VOD_SERIAL
        return GET("$apiBase/vods/search/$target?lang=PL&platform=BROWSER&keyword=$query")
    }

    override fun searchAnimeParse(response: Response): AnimesPage {
        val items = response.parseAs<SearchResponse>().items.map {
            it.toSAnime()
        }
        return AnimesPage(items, false)
    }

    override suspend fun getAnimeDetails(anime: SAnime): SAnime = if ("seasons" in anime.url) {
        client.get("$apiBase/vods/${anime.url}/detail?lang=PL&platform=BROWSER")
            .parseAs<SeasonDetails>()
            .toSAnime(anime.url.substringBefore("/seasons"))
//            .also { it.title = "${anime.title}: ${it.title}" }
    } else {
        client.get("$apiBase/vods/${anime.url}?lang=PL&platform=BROWSER").parseAs<VodDetails>().toSAnime()
    }

    override fun animeDetailsRequest(anime: SAnime): Request = if ("seasons" in anime.url) {
        GET("$apiBase/vods/${anime.url}/detail?lang=PL&platform=BROWSER")
    } else {
        GET("$apiBase/vods/${anime.url}?lang=PL&platform=BROWSER")
    }

    override fun animeDetailsParse(response: Response): SAnime {
        val details = response.parseAs<VodDetails>()
        return details.toSAnime()
    }

    override fun getAnimeUrl(anime: SAnime): String = anime.url

    override suspend fun getSeasonList(anime: SAnime): List<SAnime> {
        val seasons = client.get("$apiBase/vods/${anime.url}/seasons?lang=PL&platform=BROWSER").parseAs<SeasonsResponse>() // or as VodResponse
        return seasons.map { it.toSAnime(anime.url) }
    }

    override suspend fun getEpisodeList(anime: SAnime): List<SEpisode> {
        val id = anime.url

        // todo inslude ttrailer
        // $apiBase/1789686/videos/playlist?&videoType=TRAILER&lang=PL&platform=BROWSER

        // Movies
        if (anime.status == SAnime.COMPLETED) {
            // TODO movie metadata
            // $apiBase/vods/273997?lang=PL&platform=BROWSER
            return listOf(
                SEpisode.create().apply {
                    url = anime.url
                    name = "Film"
                },
            )
        }

        // Series
        val episodes = client.get("$apiBase/vods/$id/episodes?lang=PL&platform=BROWSER").parseAs<EpisodesResponse>()

        return episodes.map { it.toSEpisode() }
            .reversed() // sort based on default order (useful when all dates are the same)
            .sortedByDescending { it.date_upload } // sort by date
    }

    override fun episodeListParse(response: Response): List<SEpisode> = throw UnsupportedOperationException("Not Used")
    override fun seasonListParse(response: Response): List<SAnime> = throw UnsupportedOperationException("Not Used")

    override fun getEpisodeUrl(episode: SEpisode): String = episode.url

    override suspend fun getHosterList(episode: SEpisode): List<Hoster> {
        val id = episode.url
        val response = client.get("$apiBase/$id/videos/playlist?videoType=MOVIE&lang=PL&platform=BROWSER")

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

    override fun hosterListParse(response: Response): List<Hoster> = throw UnsupportedOperationException("Not Used")
    override fun latestUpdatesParse(response: Response): AnimesPage = throw UnsupportedOperationException("Not Used")
    override fun latestUpdatesRequest(page: Int): Request = throw UnsupportedOperationException("Not Used")

    // recommendations
//    $apiBase/vods/273839/sections?lang=PL&platform=BROWSER
//    $apiBase/sections/399848/recommendations?contextId=273839&lang=PL&platform=BROWSER&elementsLimit=30&userExternalUid=1e01e4e8-c65b-4854-8718-8c741c7db4ee
}
