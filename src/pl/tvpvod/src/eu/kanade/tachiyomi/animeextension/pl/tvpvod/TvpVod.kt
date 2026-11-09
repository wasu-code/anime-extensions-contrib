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
import keiyoushi.network.get
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response

@Source
abstract class TvpVod : AnimeHttpSource() {
    override val supportsLatest = false
    private val apiBase = "$baseUrl/api/products"
    private val playlistUtils by lazy { PlaylistUtils(client, headers) }
    private val firstDigitSequenceRegex = Regex("""\d+""")

    override fun popularAnimeRequest(page: Int): Request = GET("$apiBase/sections/main?elementsLimit=30&lang=PL&platform=BROWSER&firstResult=3", headers)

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
        val url = "$apiBase/vods/search/$target".toHttpUrl().newBuilder()
            .addQueryParameter("lang", "PL")
            .addQueryParameter("platform", "BROWSER")
            .addQueryParameter("keyword", query)
            .build()
        return GET(url, headers)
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
            .toSAnime(anime.url)
    } else {
        client.get("$apiBase/vods/${anime.url}?lang=PL&platform=BROWSER").parseAs<VodDetails>().toSAnime()
    }

    override fun getAnimeUrl(anime: SAnime): String {
        // Dummy values in use.
        // As long as ID is correct, website should redirect to address with proper slugs automatically.
        // That eliminates the need for network fetch or storing whole slug.
        val id = firstDigitSequenceRegex.find(anime.url)?.value
        return "$baseUrl/v,1/v,$id"
    }

    override suspend fun getSeasonList(anime: SAnime): List<SAnime> {
        val seasons = client.get("$apiBase/vods/${anime.url}/seasons?lang=PL&platform=BROWSER").parseAs<SeasonsResponse>() // or as VodResponse
        return seasons.map { it.toSAnime(anime.url) }
    }

    override suspend fun getEpisodeList(anime: SAnime): List<SEpisode> {
        // todo inslude ttrailer
        // $apiBase/1789686/videos/playlist?&videoType=TRAILER&lang=PL&platform=BROWSER usually mp4

        // Movies
        if ("seasons" !in anime.url) {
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
        val episodes = client.get("$apiBase/vods/${anime.url}/episodes?lang=PL&platform=BROWSER").parseAs<EpisodesResponse>()

        return episodes.map { it.toSEpisode() }
            .reversed()
    }

    override suspend fun getHosterList(episode: SEpisode): List<Hoster> {
        val response = client.get("$apiBase/${episode.url}/videos/playlist?videoType=MOVIE&lang=PL&platform=BROWSER")

        val vsr = response.parseAs<VideoSourcesResponse>()
        val sources = vsr.sources
        val hlsSrc = sources.hls?.first()?.src ?: ""
        val dashSrc = sources.dash?.first()?.src ?: ""
        val subtitles = vsr.subtitles?.map { it.toTrack() } ?: emptyList()

        return (
            playlistUtils.extractFromHls(
                playlistUrl = hlsSrc,
                masterHeaders = headers,
                videoHeaders = headers,
                videoNameGen = { "${it}p HLS" },
                subtitleList = subtitles,
            ) + Video(
                videoUrl = dashSrc,
                videoTitle = "default DASH",
                preferred = true,
                subtitleTracks = subtitles, //TODO convert TTML to srt
            )
            ).toHosterList()
    }

    override fun animeDetailsParse(response: Response): SAnime = throw UnsupportedOperationException("Not used")
    override fun episodeListParse(response: Response): List<SEpisode> = throw UnsupportedOperationException("Not Used")
    override fun seasonListParse(response: Response): List<SAnime> = throw UnsupportedOperationException("Not Used")
    override fun hosterListParse(response: Response): List<Hoster> = throw UnsupportedOperationException("Not Used")
    override fun latestUpdatesParse(response: Response): AnimesPage = throw UnsupportedOperationException("Not Used")
    override fun latestUpdatesRequest(page: Int): Request = throw UnsupportedOperationException("Not Used")

    // recommendations
    //    $apiBase/vods/273839/sections?lang=PL&platform=BROWSER
    //    $apiBase/sections/399848/recommendations
}
