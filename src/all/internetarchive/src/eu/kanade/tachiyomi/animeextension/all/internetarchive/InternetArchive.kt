package eu.kanade.tachiyomi.animeextension.all.internetarchive

import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Hoster.Companion.toHosterList
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate
import eu.kanade.tachiyomi.animesource.model.SAnimeSeasonUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

class InternetArchive : AnimeHttpSource() {
    override val name = "Internet Archive"
    override val baseUrl = "https://sextb.net/"
    override val lang = "all"
    override val supportsLatest = true
    override val supportsRelatedAnime = false

    private suspend fun json(url: String) = JSONObject(client.newCall(GET(url, headers)).awaitSuccess().body.string())

    private suspend fun browse(page: Int, sort: String, text: String = ""): AnimesPage {
        var q = "collection:animationandcartoons AND mediatype:movies "
        val words = text.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        if (words.isNotEmpty()) q += " AND title:($words)"

        val url = "$baseUrl/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("sort[]", sort)
            .addQueryParameter("rows", "20")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("output", "json")
            .build()

        val docs = json(url.toString()).getJSONObject("response").getJSONArray("docs")
        val list = (0 until docs.length()).map { i ->
            val item = docs.getJSONObject(i)
            val id = item.getString("identifier")
            SAnime.create().apply {
                title = item.optString("title", id)
                this.url = "/details/$id"
                thumbnail_url = "$baseUrl/services/img/$id"
            }
        }
        return AnimesPage(list, list.size == 20)
    }

    override suspend fun popularAnimeRequest(page: Int) =
        GET("$baseUrl/actress/saika-kawakita", headers)
    override suspend fun latestUpdatesRequest(page: Int) =
        GET("$baseUrl/actress/0c9t1tvk5", headers)

    override suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList) = browse(page, "downloads desc", query)

    // All MP4 files of one item, grouped so each video is one episode
    private suspend fun videos(id: String): Map<String, List<String>> {
        val files = json("$baseUrl/metadata/$id").getJSONArray("files")
        return (0 until files.length())
            .map { files.getJSONObject(it).getString("name") }
            .filter { it.endsWith(".mp4", ignoreCase = true) }
            .groupBy { it.dropLast(4).removeSuffix("_512kb").removeSuffix(".ia") }
    }

    override suspend fun getAnimeEpisodeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeEpisodeUpdate {
        val id = anime.url.substringAfterLast("/")
        val list = if (!fetchEpisodes) {
            episodes
        } else {
            videos(id).keys.sorted().mapIndexed { i, key ->
                SEpisode.create().apply {
                    name = key.substringAfterLast("/")
                    url = "/details/$id#$key"
                    episode_number = (i + 1).toFloat()
                }
            }.reversed()
        }
        anime.initialized = true
        return SAnimeEpisodeUpdate(anime, list)
    }

    override suspend fun getAnimeSeasonUpdate(
        anime: SAnime,
        seasons: List<SAnime>,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
    ) = SAnimeSeasonUpdate(anime, seasons)

    override suspend fun getHosterList(episode: SEpisode): List<Hoster> {
        val id = episode.url.substringAfter("/details/").substringBefore("#")
        val key = episode.url.substringAfter("#")
        return videos(id)[key].orEmpty().map { file ->
            val link = "$baseUrl/download".toHttpUrl().newBuilder()
                .addPathSegment(id)
                .addPathSegments(file)
                .build()
                .toString()
            Video(videoUrl = link, videoTitle = file)
        }.toHosterList()
    }
}
