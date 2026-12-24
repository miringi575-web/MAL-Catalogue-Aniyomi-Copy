package eu.kanade.tachiyomi.animeextension.all.malcatalogue

import keiyoushi.annotation.Source
import keiyoushi.network.get
import keiyoushi.source.AniSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import keiyoushi.source.model.SAnimeUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Metadata-only MyAnimeList catalogue for Aniyomi.
 * It deliberately returns no episodes or playable videos.
 */
@Source
abstract class MALCatalogue : AniSource() {
    override val supportsLatest: Boolean = false
    override suspend fun getPopularAnime(page: Int): AnimesPage {
        if (page < 1) return AnimesPage(emptyList(), false)
        val offset = (page - 1) * PAGE_SIZE
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("myanimelist.net")
            .addPathSegment("topanime.php")
            .addQueryParameter("limit", offset.toString())
            .build()
        return parseList(fetchDocument(url.toString()), page)
    }

    override suspend fun getLatestUpdates(page: Int): AnimesPage =
        // MAL does not expose a useful “latest catalogue additions” page here.
        // Returning the top catalogue is more honest than inventing an updates feed.
        getPopularAnime(page)

    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): AnimesPage {
        if (page < 1 || query.isBlank()) return AnimesPage(emptyList(), false)
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("myanimelist.net")
            .addPathSegment("anime.php")
            .addQueryParameter("q", query.trim())
            .addQueryParameter("cat", "anime")
            .addQueryParameter("show", ((page - 1) * PAGE_SIZE).toString())
            .build()
        return parseList(fetchDocument(url.toString()), page)
    }

    override suspend fun fetchAnimeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeUpdate {
        val updated = if (fetchDetails) fetchAnimeDetails(anime) else anime
        // This catalogue intentionally has no episode list or video hosting.
        return SAnimeUpdate(anime = updated, episodes = if (fetchEpisodes) emptyList() else episodes)
    }

    override suspend fun fetchHosterList(episode: SEpisode): List<Hoster> = emptyList()

    override suspend fun fetchVideoList(hoster: Hoster): List<Video> = emptyList()

    private suspend fun fetchAnimeDetails(anime: SAnime): SAnime {
        val document = fetchDocument("$MAL_BASE${anime.url}")
        val title = document.selectFirst("h1.title-name strong")?.text()?.trim()
            ?: document.selectFirst("h1.title-name")?.text()?.trim()
            ?: anime.title
        val synopsis = document.selectFirst("p[itemprop=description]")?.text()?.trim()
            ?: document.selectFirst("span[itemprop=description]")?.text()?.trim()
            ?: document.selectFirst(".js-scrollfix-bottom-rel")?.text()?.trim()
            ?: anime.description.orEmpty()
        val genres = document.select("span[itemprop=genre]").map { it.text().trim() }
            .filter { it.isNotBlank() }
        return anime.apply {
            this.title = title
            description = synopsis
            genre = genres.joinToString(", ").ifBlank { anime.genre.orEmpty() }
            initialized = true
        }
    }

    private suspend fun fetchDocument(url: String): Document {
        val response = client.get(url)
        return Jsoup.parse(response.body.string(), MAL_BASE)
    }

    private fun parseList(document: Document, page: Int): AnimesPage {
        val entries = linkedMapOf<String, SAnime>()
        val rows = document.select("tr.ranking-list, tr")
        for (row in rows) {
            val titleLink = row.selectFirst("a.hoverinfo_trigger[href*=/anime/], a[href*=/anime/]") ?: continue
            val href = titleLink.attr("href")
            val id = ANIME_ID.find(href)?.groupValues?.get(1) ?: continue
            val title = titleLink.text().trim().ifBlank { continue }
            val image = row.selectFirst("img")
            val cover = image?.let {
                it.attr("data-src").ifBlank { it.attr("data-srcset").substringBefore(" ") }
                    .ifBlank { it.attr("src") }
            }.orEmpty()
            val anime = SAnime.create().apply {
                url = "/anime/$id"
                this.title = title
                thumbnail_url = cover
                initialized = false
            }
            entries.putIfAbsent(id, anime)
        }
        val list = entries.values.toList()
        return AnimesPage(list, list.size >= PAGE_SIZE || document.selectFirst(".pagination a.next, a.next") != null)
    }

    private companion object {
        const val MAL_BASE = "https://myanimelist.net"
        const val PAGE_SIZE = 50
        val ANIME_ID = Regex("/anime/(\\d+)")
    }
}
