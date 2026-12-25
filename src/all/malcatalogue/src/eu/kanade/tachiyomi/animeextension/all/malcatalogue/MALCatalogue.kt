package eu.kanade.tachiyomi.animeextension.all.malcatalogue

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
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
import keiyoushi.utils.addListPreference
import keiyoushi.utils.addSwitchPreference
import keiyoushi.utils.getPreferencesLazy
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.delay

/**
 * Metadata-only MyAnimeList catalogue for Aniyomi.
 * It deliberately returns no episodes or playable videos.
 * Catalogue data is provided by Tenrai, an unofficial read-only MAL API.
 */
@Source
abstract class MALCatalogue : AniSource(), ConfigurableAnimeSource {
    override val supportsLatest: Boolean = true

    private val preferences: SharedPreferences by getPreferencesLazy()

    override suspend fun getPopularAnime(page: Int): AnimesPage {
        if (page < 1) return AnimesPage(emptyList(), false)
        if (page == 1) refreshStudiosIfNeeded()
        val url = animeListUrl(page)
            .addQueryParameter("order_by", "popularity")
            .addQueryParameter("sort", "asc")
            .build()
        return fetchAnimePage(url)
    }

    override suspend fun getLatestUpdates(page: Int): AnimesPage {
        if (page < 1) return AnimesPage(emptyList(), false)
        if (page == 1) refreshStudiosIfNeeded()
        val url = animeListUrl(page)
            .addQueryParameter("order_by", "added")
            .addQueryParameter("sort", "desc")
            // Tenrai caches public list responses for hours. exclude_ids disables
            // response caching; MAL IDs start above zero, so this excludes nothing.
            .addQueryParameter("exclude_ids", "0")
            .build()
        return fetchAnimePage(url)
    }

    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): AnimesPage {
        if (page < 1) return AnimesPage(emptyList(), false)

        val filterList = filters.filterOrDefault()
        val studioFilter = filterList.filterIsInstance<StudioFilter>().firstOrNull()
        val studioId = studioFilter?.selectedStudioId()
        val url = animeListUrl(page).apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())

            val types = filterList.filterIsInstance<TypeFilter>().firstOrNull()
            types?.included()?.takeIf { it.isNotEmpty() }?.let {
                addQueryParameter("type", it.joinToString(","))
            }
            types?.excluded()?.takeIf { it.isNotEmpty() }?.let {
                addQueryParameter("type_exclude", it.joinToString(","))
            }

            studioId?.let { addQueryParameter("producers", it.toString()) }

            val groups = filterList.filterIsInstance<TagGroup>()
            val includedIds = groups.flatMap { it.includedIds() }.distinct()
            val excludedIds = groups.flatMap { it.excludedIds() }.distinct()
            if (includedIds.isNotEmpty()) addQueryParameter("genres", includedIds.joinToString(","))
            if (excludedIds.isNotEmpty()) addQueryParameter("genres_exclude", excludedIds.joinToString(","))

            val selectedSeason = filterList.filterIsInstance<SeasonFilter>().firstOrNull()?.value()
            filterList.filterIsInstance<YearFilter>().firstOrNull()?.state
                ?.trim()?.takeIf { it.matches(Regex("\\d{4}")) }?.let {
                    addQueryParameter(if (selectedSeason == null) "year" else "season_year", it)
                } ?: run {
                    filterList.filterIsInstance<MinYearFilter>().firstOrNull()?.state
                        ?.trim()?.takeIf { it.matches(Regex("\\d{4}")) }?.let {
                            addQueryParameter("min_year", it)
                        }
                    filterList.filterIsInstance<MaxYearFilter>().firstOrNull()?.state
                        ?.trim()?.takeIf { it.matches(Regex("\\d{4}")) }?.let {
                            addQueryParameter("max_year", it)
                        }
                }

            selectedSeason?.let { addQueryParameter("season", it) }

            val sort = filterList.filterIsInstance<SortFilter>().firstOrNull()
            sort?.let {
                addQueryParameter("order_by", it.orderBy())
                addQueryParameter("sort", it.direction())
            }
        }.build()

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

    override fun getFilterList(): AnimeFilterList = AnimeFilterList(
        TypeFilter(),
        TagGroup("Genres", GENRES),
        TagGroup("Explicit genres", EXPLICIT_GENRES),
        TagGroup("Themes", THEMES),
        TagGroup("Demographics", DEMOGRAPHICS),
        YearFilter(),
        MinYearFilter(),
        MaxYearFilter(),
        SeasonFilter(),
        SortFilter(),
        StudioFilter(loadStudios()),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        screen.addSwitchPreference(
            key = PREF_SHOW_ADULT,
            title = "Show adult content",
            summary = "Include Ecchi, Erotica and Hentai entries in catalogue results.",
            default = false,
        )
        screen.addListPreference(
            key = PREF_TITLE_LANGUAGE,
            title = "Main title language",
            summary = "%s",
            entries = TITLE_LANGUAGE_ENTRIES.toList(),
            entryValues = TITLE_LANGUAGE_VALUES.toList(),
            default = TITLE_LANGUAGE_DEFAULT,
        )
    }

    private fun animeListUrl(page: Int): HttpUrl.Builder =
        HttpUrl.Builder()
            .scheme("https")
            .host("api.tenrai.org")
            .addPathSegment("v1")
            .addPathSegment("anime")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .apply {
                if (!preferences.getBoolean(PREF_SHOW_ADULT, false)) {
                    addQueryParameter("sfw", "true")
                }
            }

    private suspend fun fetchAnimePage(url: HttpUrl): AnimesPage {
        val response = client.get(url.toString())
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful || body.isBlank()) return AnimesPage(emptyList(), false)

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
        val url = "$API_BASE/anime/$id/full"
        val request = url.toHttpUrlOrNull()?.newBuilder()?.apply {
            if (!preferences.getBoolean(PREF_SHOW_ADULT, false)) {
                addQueryParameter("sfw", "true")
            }
        }?.build()?.toString() ?: url

        val response = client.get(request)
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful || body.isBlank()) return anime

        val data = runCatching { JSONObject(body).optJSONObject("data") }.getOrNull()
            ?: return anime
        val staffResponse = client.get("$API_BASE/anime/$id/staff")
        val staffBody = staffResponse.body?.string().orEmpty()
        val originalCreators = if (staffResponse.isSuccessful && staffBody.isNotBlank()) {
            parseOriginalCreators(staffBody)
        } else {
            emptyList()
        }
        return parseAnime(data, originalCreators, initialized = true) ?: anime
    }

    private suspend fun refreshStudiosIfNeeded() {
        val lastUpdated = preferences.getLong(PREF_STUDIOS_UPDATED, 0L)
        val cacheIsFresh = System.currentTimeMillis() - lastUpdated < STUDIO_CACHE_TTL
        if (cacheIsFresh && loadStudios().isNotEmpty()) return

        val studios = mutableListOf<StudioEntry>()
        var page = 1
        var lastPage = 1

        while (page <= lastPage) {
            val url = HttpUrl.Builder()
                .scheme("https")
                .host("api.tenrai.org")
                .addPathSegments("v1/producers")
                .addQueryParameter("role", "studio")
                .addQueryParameter("order_by", "name")
                .addQueryParameter("sort", "asc")
                .addQueryParameter("page", page.toString())
                .addQueryParameter("limit", "100")
                .apply {
                    if (!preferences.getBoolean(PREF_SHOW_ADULT, false)) {
                        addQueryParameter("sfw", "true")
                    }
                }
                .build()

            val response = client.get(url.toString())
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful || body.isBlank()) return

            val root = runCatching { JSONObject(body) }.getOrNull() ?: return
            val data = root.optJSONArray("data") ?: return
            for (index in 0 until data.length()) {
                val item = data.optJSONObject(index) ?: continue
                val id = item.optInt("mal_id", 0)
                val name = item.producerDisplayName()
                if (id > 0 && !name.isNullOrBlank()) {
                    studios += StudioEntry(id, name)
                }
            }

            lastPage = root.optJSONObject("pagination")?.optInt("last_visible_page", page) ?: page
            page++
            if (page <= lastPage) delay(260)
        }

        if (studios.isNotEmpty()) {
            val json = JSONArray()
            studios.distinctBy { it.id }.forEach { studio ->
                json.put(JSONObject().put("id", studio.id).put("name", studio.name))
            }
            preferences.edit()
                .putString(PREF_STUDIOS, json.toString())
                .putLong(PREF_STUDIOS_UPDATED, System.currentTimeMillis())
                .apply()
        }
    }

    private fun loadStudios(): List<StudioEntry> {
        val json = runCatching {
            JSONArray(preferences.getString(PREF_STUDIOS, "[]").orEmpty())
        }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until json.length()) {
                val item = json.optJSONObject(index) ?: continue
                val id = item.optInt("id", 0)
                val name = item.optNullableString("name")
                if (id > 0 && !name.isNullOrBlank()) add(StudioEntry(id, name))
            }
        }
    }

    private fun JSONObject.producerDisplayName(): String? {
        val titles = optJSONArray("titles") ?: return null
        var fallback: String? = null
        for (index in 0 until titles.length()) {
            val title = titles.optJSONObject(index) ?: continue
            val value = title.optNullableString("title") ?: continue
            val type = title.optNullableString("type").orEmpty()
            if (type.equals("Default", ignoreCase = true)) return value
            if (fallback == null || type.equals("English", ignoreCase = true)) fallback = value
        }
        return fallback
    }

    private fun parseOriginalCreators(body: String): List<String> {
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
            ?: return emptyList()
        val names = mutableListOf<String>()
        for (index in 0 until data.length()) {
            val item = data.optJSONObject(index) ?: continue
            val positions = item.optJSONArray("positions") ?: continue
            val isOriginalCreator = (0 until positions.length()).any {
                positions.optString(it).equals("Original Creator", ignoreCase = true)
            }
            if (!isOriginalCreator) continue
            val name = item.optJSONObject("person")?.optNullableString("name")
            if (!name.isNullOrBlank()) names += name
        }
        return names.distinct()
    }

    private fun parseAnime(
        data: JSONObject,
        originalCreators: List<String> = emptyList(),
        initialized: Boolean = false,
    ): SAnime? {
        val id = data.optInt("mal_id", 0)
        if (id <= 0) return null

        val defaultTitle = data.optNullableString("title").orEmpty()
        val englishTitle = data.optNullableString("title_english")
        val japaneseTitle = data.optNullableString("title_japanese")
        val title = when (preferences.getString(PREF_TITLE_LANGUAGE, TITLE_LANGUAGE_DEFAULT)) {
            "english" -> englishTitle ?: defaultTitle
            "japanese" -> japaneseTitle ?: defaultTitle
            else -> defaultTitle
        }
        if (title.isBlank()) return null

        val images = data.optJSONObject("images")
        val image = images?.optJSONObject("webp") ?: images?.optJSONObject("jpg")
        val cover = image?.optNullableString("large_image_url")
            ?: image?.optNullableString("image_url")
            ?: image?.optNullableString("small_image_url").orEmpty()

        val synopsis = data.optNullableString("synopsis").orEmpty()
        val type = data.optNullableString("type") ?: "Unknown"
        val episodes = if (data.isNull("episodes")) "Unknown" else data.optInt("episodes").toString()
        val aired = data.optJSONObject("aired")?.optNullableString("string") ?: "Unknown"
        val status = data.optNullableString("status") ?: "Unknown"
        val score = if (data.isNull("score")) "N/A" else data.optDouble("score").let {
            if (it > 0.0) String.format(java.util.Locale.US, "%.2f/10", it) else "N/A"
        }
        val titles = buildList {
            addIfPresent("Default", defaultTitle)
            addIfPresent("English", englishTitle)
            addIfPresent("Japanese / Original", japaneseTitle)
            val synonyms = data.optJSONArray("title_synonyms")
            if (synonyms != null) {
                for (i in 0 until synonyms.length()) {
                    synonyms.optString(i).takeIf { it.isNotBlank() && it != "null" }?.let(::add)
                }
            }
            val titleEntries = data.optJSONArray("titles")
            if (titleEntries != null) {
                for (i in 0 until titleEntries.length()) {
                    val item = titleEntries.optJSONObject(i) ?: continue
                    val kind = item.optNullableString("type") ?: "Alternative"
                    val value = item.optNullableString("title") ?: continue
                    add("$kind: $value")
                }
            }
        }.distinct()

        val studios = data.optJSONArray("studios").toNameList()
        val producers = data.optJSONArray("producers").toNameList()
        val licensors = data.optJSONArray("licensors").toNameList()
        val genres = data.optJSONArray("genres").toNameList()
        val themes = data.optJSONArray("themes").toNameList()
        val demographics = data.optJSONArray("demographics").toNameList()
        val season = data.optNullableString("season")?.replaceFirstChar { it.uppercase() }
        val year = if (data.isNull("year")) null else data.optInt("year").takeIf { it > 0 }?.toString()

        val details = mutableListOf<String>()
        details += "Rating: $score"
        details += "Type: $type"
        details += "Episodes: $episodes"
        details += "Release date: $aired"
        details += "Status: $status"
        if (season != null || year != null) details += "Season: ${listOfNotNull(season, year).joinToString(" ")}"
        if (originalCreators.isNotEmpty()) details += "Original Creator: ${originalCreators.joinToString(", ")}"
        if (studios.isNotEmpty()) details += "Studios: ${studios.joinToString(", ")}"
        if (producers.isNotEmpty()) details += "Producers: ${producers.joinToString(", ")}"
        if (licensors.isNotEmpty()) details += "Licensors: ${licensors.joinToString(", ")}"
        if (genres.isNotEmpty()) details += "Genres: ${genres.joinToString(", ")}"
        if (themes.isNotEmpty()) details += "Themes: ${themes.joinToString(", ")}"
        if (demographics.isNotEmpty()) details += "Demographics: ${demographics.joinToString(", ")}"
        if (titles.isNotEmpty()) details += "Alternative titles:\n${titles.joinToString("\n")}"
        if (synopsis.isNotBlank()) details += synopsis

        val allGenres = (genres + themes + demographics).distinct().joinToString(", ")
        return SAnime.create().apply {
            url = "/anime/$id"
            this.title = title
            author = originalCreators.takeIf { it.isNotEmpty() }?.joinToString(", ")
                ?: if (initialized) "No original creator credited" else null
            thumbnail_url = cover
            description = details.joinToString("\n\n")
            genre = allGenres
            this.initialized = initialized
        }
    }

    private fun MutableList<String>.addIfPresent(label: String, value: String?) {
        if (!value.isNullOrBlank()) add("$label: $value")
    }

    private fun JSONArray?.toNameList(): List<String> {
        if (this == null) return emptyList()
        val names = mutableListOf<String>()
        for (index in 0 until length()) {
            val name = optJSONObject(index)?.optNullableString("name")
            if (!name.isNullOrBlank()) names += name
        }
        return names
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private companion object {
        const val API_BASE = "https://api.tenrai.org/v1"
        const val PAGE_SIZE = 25
        const val PREF_SHOW_ADULT = "show_adult_content"
        const val PREF_TITLE_LANGUAGE = "main_title_language"
        const val PREF_STUDIOS = "mal_studio_catalogue"
        const val PREF_STUDIOS_UPDATED = "mal_studio_catalogue_updated"
        const val STUDIO_CACHE_TTL = 6 * 60 * 60 * 1000L
        const val TITLE_LANGUAGE_DEFAULT = "romaji"
        val TITLE_LANGUAGE_ENTRIES = arrayOf("Romaji", "English", "Japanese / Original")
        val TITLE_LANGUAGE_VALUES = arrayOf("romaji", "english", "japanese")
        val ANIME_ID = Regex("/anime/(\\d+)")
    }
}
