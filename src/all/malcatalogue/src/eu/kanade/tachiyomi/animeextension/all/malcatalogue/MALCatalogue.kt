package eu.kanade.tachiyomi.animeextension.all.malcatalogue

import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import keiyoushi.annotation.Source
import keiyoushi.network.get
import keiyoushi.source.AniSource
import keiyoushi.source.model.SAnimeUpdate
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject

/**
 * Metadata-only MyAnimeList catalogue for Aniyomi.
 * It deliberately returns no episodes or playable videos.
 *
 * Catalogue data is provided by Tenrai, an unofficial read-only API mirror
 * of MyAnimeList's public catalogue.
 */
@Source
abstract class MALCatalogue : AniSource() {
    override val supportsLatest: Boolean = true

    override suspend fun getPopularAnime(page: Int): AnimesPage {
        if (page < 1) return AnimesPage(emptyList(), false)

        val url = animeListUrl(page)
            .addQueryParameter("order_by", "popularity")
            .addQueryParameter("sort", "asc")
            .build()

        return fetchAnimePage(url)
    }

    override suspend fun getLatestUpdates(page: Int): AnimesPage {
        if (page < 1) return AnimesPage(emptyList(), false)

        val url = animeListUrl(page)
            .addQueryParameter("order_by", "added")
            .addQueryParameter("sort", "desc")
            .build()

        return fetchAnimePage(url)
    }

    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): AnimesPage {
        if (page < 1 || query.isBlank()) return AnimesPage(emptyList(), false)

        val url = animeListUrl(page)
            .addQueryParameter("q", query.trim())
            .build()

        return fetchAnimePage(url)
    }

    override suspend fun fetchAnimeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeUpdate {
        val updated = if (fetchDetails) fetchAnimeDetails(anime) else anime
        return SAnimeUpdate(
            anime = updated,
            episodes = if (fetchEpisodes) emptyList() else episodes,
        )
    }

    override suspend fun fetchHosterList(episode: SEpisode): List<Hoster> = emptyList()

    override suspend fun fetchVideoList(hoster: Hoster): List<Video> = emptyList()

    private fun animeListUrl(page: Int): HttpUrl.Builder =
        HttpUrl.Builder()
            .scheme("https")
            .host("api.tenrai.org")
            .addPathSegment("v1")
            .addPathSegment("anime")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", PAGE_SIZE.toString())

    private suspend fun fetchAnimePage(url: HttpUrl): AnimesPage {
        val response = client.get(url.toString())
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful || body.isBlank()) {
            return AnimesPage(emptyList(), false)
        }

        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: return AnimesPage(emptyList(), false)
        val data = root.optJSONArray("data") ?: JSONArray()
        val animeList = mutableListOf<SAnime>()

        for (index in 0 until data.length()) {
            val item = data.optJSONObject(index) ?: continue
            parseAnime(item)?.let(animeList::add)
        }

        val hasNextPage = root.optJSONObject("pagination")
            ?.optBoolean("has_next_page", false) ?: false

        return AnimesPage(animeList, hasNextPage)
    }

    private suspend fun fetchAnimeDetails(anime: SAnime): SAnime {
        val id = ANIME_ID.find(anime.url)?.groupValues?.get(1) ?: return anime
        val url = "$API_BASE/anime/$id"
        val response = client.get(url)
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful || body.isBlank()) return anime

        val data = runCatching {
            JSONObject(body).optJSONObject("data")
        }.getOrNull() ?: return anime

        return parseAnime(data) ?: anime
    }

    private fun parseAnime(data: JSONObject): SAnime? {
        val id = data.optInt("mal_id", 0)
        if (id <= 0) return null

        val defaultTitle = data.optNullableString("title").orEmpty()
        val englishTitle = data.optNullableString("title_english")
        val title = englishTitle?.takeIf { it.isNotBlank() } ?: defaultTitle
        if (title.isBlank()) return null

        val images = data.optJSONObject("images")
        val image = images?.optJSONObject("webp") ?: images?.optJSONObject("jpg")
        val cover = image?.optNullableString("large_image_url")
            ?: image?.optNullableString("image_url")
            ?: image?.optNullableString("small_image_url")
            .orEmpty()

        val synopsis = data.optNullableString("synopsis").orEmpty()
        val type = data.optNullableString("type") ?: "Unknown"
        val episodes = if (data.isNull("episodes")) "Unknown" else data.optInt("episodes").toString()
        val aired = data.optJSONObject("aired")?.optNullableString("string") ?: "Unknown"
        val status = data.optNullableString("status").orEmpty()
        val genres = data.optJSONArray("genres").toGenreNames()

        val details = mutableListOf<String>()
        details += "Type: $type"
        details += "Episodes: $episodes"
        details += "Release date: $aired"
        if (status.isNotBlank()) details += "Status: $status"
        if (synopsis.isNotBlank()) details += synopsis

        return SAnime.create().apply {
            url = "/anime/$id"
            this.title = title
            thumbnail_url = cover
            description = details.joinToString("\n\n")
            genre = genres
            initialized = true
        }
    }

    private fun JSONArray?.toGenreNames(): String {
        if (this == null) return ""
        val names = mutableListOf<String>()
        for (index in 0 until length()) {
            val name = optJSONObject(index)?.optNullableString("name")
            if (!name.isNullOrBlank()) names += name
        }
        return names.joinToString(", ")
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private companion object {
        const val API_BASE = "https://api.tenrai.org/v1"
        const val PAGE_SIZE = 25
        val ANIME_ID = Regex("/anime/(\\d+)")
    }
}
