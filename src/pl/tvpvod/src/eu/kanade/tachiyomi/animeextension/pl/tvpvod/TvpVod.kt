package eu.kanade.tachiyomi.animeextension.pl.tvpvod

import aniyomi.lib.playlistutils.PlaylistUtils
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Hoster.Companion.toHosterList
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import keiyoushi.annotation.Source
import keiyoushi.network.get
import keiyoushi.source.AniSource
import keiyoushi.source.model.Related
import keiyoushi.source.model.SAnimeSeasonUpdate
import keiyoushi.source.model.SAnimeUpdate
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class TvpVod : AniSource() {
    override val supportsLatest = false
    override val hasRelatedAnime = true
    private val apiBase = "$baseUrl/api/products"
    private val playlistUtils by lazy { PlaylistUtils(client, headers) }
    private val firstDigitSequenceRegex = Regex("""\d+""")

    override suspend fun getPopularAnime(page: Int): AnimesPage {
        val sections = client.get("$apiBase/sections/main?elementsLimit=30&lang=PL&platform=BROWSER&firstResult=3")
            .parseAs<HomepageResponse>()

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

    private suspend fun getListing(page: Int, filters: AnimeFilterList): AnimesPage {
        val offset = (page - 1) * 100

        val type = filters.firstInstance<TypeFilter>().value
        val mainCategoryId: String? = when (type) {
            Type.VOD -> "136"
            Type.SERIAL -> "18"
            else -> null
        }
        val sort = filters.firstInstance<SortFilter>()

        val url = "$apiBase/vods".toHttpUrl().newBuilder()
            .addQueryParameter("firstResult", offset.toString())
            .addQueryParameter("maxResults", "100")
            .addQueryParameter("lang", "PL")
            .addQueryParameter("platform", "BROWSER")
            .addQueryParameter("sort", sort.value)
            .addQueryParameter("order", sort.order)
            .apply {
                mainCategoryId?.let {
                    addQueryParameter("mainCategoryId[]", it)
                }
            }
            .build()

        val res = client.get(url)
            .parseAs<SearchResponse>()

        val items = res
            .items
            .map(VodItem::toSAnime)

        return AnimesPage(items, res.meta.hasNextPage)
    }

    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): AnimesPage {
        if (query.isBlank()) return getListing(page, filters)

        val offset = (page - 1) * 100

        val target = filters.firstInstance<TypeFilter>().value
        val url = "$apiBase/vods/search/$target".toHttpUrl().newBuilder()
            .addQueryParameter("firstResult", offset.toString())
            .addQueryParameter("maxResults", "100")
            .addQueryParameter("platform", "BROWSER")
            .addQueryParameter("keyword", query)
            .build()

        val res = client.get(url)
            .parseAs<SearchResponse>()

        val items = res
            .items
            .map(VodItem::toSAnime)

        return AnimesPage(items, res.meta.hasNextPage)
    }

    private suspend fun fetchAnimeDetails(anime: SAnime) = if ("seasons" in anime.url) {
        client.get("$apiBase/vods/${anime.url}/detail?lang=PL&platform=BROWSER")
            .parseAs<SeasonDetails>()
            .toSAnime(anime)
    } else {
        client.get("$apiBase/vods/${anime.url}?lang=PL&platform=BROWSER")
            .parseAs<VodDetails>()
            .toSAnime()
    }

    override suspend fun fetchAnimeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeUpdate {
        val a = if (!fetchDetails) anime else fetchAnimeDetails(anime)

        val ep = if ("seasons" !in anime.url) {
            // Movies
            val details = client.get("$apiBase/vods/${anime.url}?lang=PL&platform=BROWSER").parseAs<VodDetails>()
            listOfNotNull(
                SEpisode.create().apply {
                    name = "Zwiastun"
                    url = details.id.toString() + "T"
                    episode_number = 0f
                    fillermark = true
                }.takeIf { details.trailer },
                details.toSEpisode(),
            )
        } else {
            // Series
            client.get("$apiBase/vods/${anime.url}/episodes?lang=PL&platform=BROWSER").parseAs<EpisodesResponse>()
                .map { it.toSEpisode() }
                .reversed()
        }

        return SAnimeUpdate(a, episodes = ep)
    }

    override fun getAnimeUrl(anime: SAnime): String {
        // Dummy values in use.
        // As long as ID is correct, website should redirect to address with proper slugs automatically.
        // That eliminates the need for network fetch or storing whole slug.
        // TODO(lib17): use memo
        val id = firstDigitSequenceRegex.find(anime.url)?.value
        return "$baseUrl/v,1/v,$id"
    }

    override suspend fun fetchAnimeSeasonUpdate(
        anime: SAnime,
        seasons: List<SAnime>,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
    ): SAnimeSeasonUpdate {
        val a = if (!fetchDetails) anime else fetchAnimeDetails(anime)

        val s = client.get("$apiBase/vods/${anime.url}/seasons?lang=PL&platform=BROWSER")
            .parseAs<SeasonsResponse>() // or as VodResponse
            .map { it.toSAnime(a) }

        return SAnimeSeasonUpdate(a, s)
    }

    override suspend fun fetchHosterList(episode: SEpisode): List<Hoster> {
        val isTrailer = episode.fillermark
        val videType = if (isTrailer) "TRAILER" else "MOVIE"
        val response = client.get("$apiBase/${episode.url.removeSuffix("T")}/videos/playlist?videoType=$videType&lang=PL&platform=BROWSER")

        val vsr = response.parseAs<VideoSourcesResponse>()
        val sources = vsr.sources
        val subtitles = vsr.subtitles?.map { it.toTrack() }.orEmpty()

        val videos = buildList {
            // HLS
            sources.hls.orEmpty().forEach { hls ->
                addAll(
                    playlistUtils.extractFromHls(
                        playlistUrl = hls.src,
                        masterHeaders = headers,
                        videoHeaders = headers,
                        videoNameGen = { "${it}p HLS" },
                        subtitleList = subtitles,
                    ),
                )
            }

            // DASH
            sources.dash.orEmpty().forEach { dash ->
                add(
                    Video(
                        videoUrl = dash.src,
                        videoTitle = "default DASH",
                        preferred = true,
                        subtitleTracks = subtitles,
                    ),
                )
            }

            // MP4
            sources.mp4.orEmpty().forEach { mp4 ->
                add(
                    Video(
                        videoUrl = mp4.src,
                        videoTitle = "MP4",
                        subtitleTracks = subtitles,
                    ),
                )
            }
        }

        return videos.toHosterList()
    }

    override fun getFilterList(): AnimeFilterList = AnimeFilterList(
        TypeFilter(),
        SortFilter(),
    )

    private class TypeFilter :
        AnimeFilter.Select<String>(
            "Typ treści",
            OPTIONS.map { it.first }.toTypedArray(),
        ) {
        val value: Type
            get() = OPTIONS[state].second

        companion object {
            private val OPTIONS = arrayOf(
                "Wszystko" to Type.VOD_SERIAL,
                "Filmy" to Type.VOD,
                "Seriale" to Type.SERIAL,
            )
        }
    }

    private class SortFilter :
        AnimeFilter.Sort(
            "Sortuj",
            OPTIONS.map { it.first }.toTypedArray(),
            Selection(0, false),
        ) {
        val value: String
            get() = OPTIONS[state?.index ?: 0].second

        val order: String
            get() = if (state?.ascending ?: false) "asc" else "desc"

        companion object {
            private val OPTIONS = arrayOf(
                "Data dodania" to "createdAt",
                "Rok produkcji" to "year",
                "Alfabetycznie" to "title",
            )
        }
    }

    override suspend fun fetchRelatedAnime(anime: SAnime): List<Related> {
        val id = firstDigitSequenceRegex.find(anime.url)?.value
        val recommendationsSection = client.get("$apiBase/sections/399848/recommendations?contextId=$id&lang=PL&platform=BROWSER")
            .parseAs<RecommendationsResponse>()

        val items = recommendationsSection
            .elements
            .map { it.item.toSAnime() }

        return listOf(Related(recommendationsSection.title, items))
    }
}
