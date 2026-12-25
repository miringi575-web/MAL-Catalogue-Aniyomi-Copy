package eu.kanade.tachiyomi.extension.all.malcataloguemanga

import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getPreferencesLazy
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.util.Locale

/** Metadata-only MAL manga catalogue. It deliberately provides no chapters or readable pages. */
@Source
abstract class MALCatalogueManga : KeiSource(), ConfigurableSource {
    private val preferences by getPreferencesLazy()

    override val supportsLatest = true
    override val supportsFilterFetching = true

    override fun getHomeUrl(): String = MAL_MANGA_URL
    override fun getMangaUrl(manga: SManga): String = MAL_MANGA_URL + "/" + manga.url

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        addListPreference(
            screen, PREF_TITLE_LANGUAGE, "Main title language",
            arrayOf("Japanese / Original", "English", "MAL default"),
            arrayOf("japanese", "english", "default"), "japanese",
        )
        MultiSelectListPreference(screen.context).apply {
            key = PREF_CONTENT_RATING
            title = "Content Rating"
            summary = "%s"
            entries = arrayOf("Safe", "Erotica", "Hentai")
            entryValues = arrayOf("safe", "erotica", "hentai")
            setDefaultValue(setOf("safe"))
        }.also(screen::addPreference)
        addListPreference(
            screen, PREF_COVER_VOLUME, "Cover volume",
            arrayOf("First Volume", "Latest Volume"),
            arrayOf("first", "latest"), "first",
        )
        addListPreference(
            screen, PREF_COVER_QUALITY, "Cover quality",
            arrayOf("Low", "Medium", "High"),
            arrayOf("low", "medium", "high"), "medium",
        )
    }

    private fun addListPreference(
        screen: PreferenceScreen,
        key: String,
        titleText: String,
        labels: Array<String>,
        values: Array<String>,
        defaultValue: String,
    ) {
        ListPreference(screen.context).apply {
            this.key = key
            title = titleText
            summary = "%s"
            entries = labels
            entryValues = values
            setDefaultValue(defaultValue)
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page < 1) return MangasPage(emptyList(), false)
        val url = mangaListUrl(page)
            .addQueryParameter("order_by", "members")
            .addQueryParameter("sort", "desc")
            .applyDefaultContentRating()
            .build()
        return fetchMangaPage(url)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        if (page < 1) return MangasPage(emptyList(), false)
        val url = mangaListUrl(page)
            .addQueryParameter("order_by", "mal_id")
            .addQueryParameter("sort", "desc")
            .applyDefaultContentRating()
            .build()
        return fetchMangaPage(url)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (page < 1) return MangasPage(emptyList(), false)

        val authorName = filters.filterIsInstance<AuthorFilter>().firstOrNull()?.state.orEmpty()
        val authorIds = if (authorName.isNotBlank()) findExactAuthorIds(authorName) else emptyList()
        if (authorName.isNotBlank() && authorIds.isEmpty()) return MangasPage(emptyList(), false)

        val selectedLetter = filters.filterIsInstance<LetterFilter>().firstOrNull()?.value()
        val adapted = filters.filterIsInstance<AdaptedFilter>().firstOrNull()?.value()
        if (adapted == "airing" || adapted == "upcoming") {
            if (query.isBlank() && authorIds.isEmpty() && selectedLetter == null) {
                return fetchMangaPage(adaptedMangaUrl(page, adapted, filters))
            }
            return fetchAdaptedSearchPage(page, adapted, query, authorIds, filters, selectedLetter)
        }

        val url = mangaListUrl(page).apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            else selectedLetter?.let { addQueryParameter("letter", it) }
            if (adapted == "all") addQueryParameter("adapted", "true")
            applyCommonFilters(filters, authorIds)
        }.build()
        return fetchMangaPage(url)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host !in MAL_HOSTS || url.pathSegments.firstOrNull() != "manga") return null
        val id = url.pathSegments.getOrNull(1)?.toIntOrNull() ?: return null
        return fetchMangaDetails(SManga(id.toString(), ""))
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) emptyList() else chapters },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()

    override suspend fun fetchFilterData(): JsonElement {
        val magazines = JSONArray()
        var page = 1
        var lastPage = 1
        while (page <= lastPage && page <= MAX_MAGAZINE_PAGES) {
            val url = apiUrl("magazines")
                .addQueryParameter("order_by", "name")
                .addQueryParameter("sort", "asc")
                .addQueryParameter("page", page.toString())
                .addQueryParameter("limit", "100")
                .build()
            val root = fetchJson(url) ?: throw IOException("Could not load MAL magazine list")
            val data = root.optJSONArray("data") ?: JSONArray()
            for (index in 0 until data.length()) {
                data.optJSONObject(index)?.let { magazines.put(it) }
            }
            lastPage = root.optJSONObject("pagination")?.optInt("last_visible_page", page) ?: page
            page++
            if (page <= lastPage) delay(API_REQUEST_DELAY)
        }
        return Json.parseToJsonElement(JSONObject().put("data", magazines).toString())
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val magazines = runCatching {
            val array = JSONObject(data?.toString().orEmpty()).optJSONArray("data") ?: JSONArray()
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optInt("mal_id", 0)
                    val name = item.optNullableString("name")
                    if (id > 0 && !name.isNullOrBlank()) add(MagazineEntry(id, name))
                }
            }.distinctBy { it.id }.sortedBy { it.name.lowercase(Locale.ROOT) }
        }.getOrDefault(emptyList())

        return FilterList(
            TypeFilter(),
            LetterFilter(),
            AdaptedFilter(),
            TagGroup("Genres", GENRES),
            ExplicitFilter(),
            TagGroup("Themes", THEMES),
            TagGroup("Demographics", DEMOGRAPHICS),
            StatusFilter(),
            AuthorFilter(),
            YearFilter(),
            MinYearFilter(),
            MaxYearFilter(),
            MagazineFilter(magazines),
            SortFilter(),
        )
    }

    private fun mangaListUrl(page: Int): HttpUrl.Builder = apiUrl("manga")
        .addQueryParameter("page", page.toString())
        .addQueryParameter("limit", PAGE_SIZE.toString())

    private fun adaptedMangaUrl(page: Int, adapted: String, filters: FilterList): HttpUrl =
        apiUrl("manga", "adapted")
            .addQueryParameter("filter", adapted)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .apply { applyCommonFilters(filters, emptyList()) }
            .build()

    private fun HttpUrl.Builder.applyCommonFilters(filters: FilterList, authorIds: List<Int>): HttpUrl.Builder {
        val types = filters.filterIsInstance<TypeFilter>().firstOrNull()
        types?.includedTypes()?.takeIf { it.isNotEmpty() }?.let {
            addQueryParameter("type", it.joinToString(","))
        }
        types?.excludedTypes()?.takeIf { it.isNotEmpty() }?.let {
            addQueryParameter("type_exclude", it.joinToString(","))
        }

        val statuses = filters.filterIsInstance<StatusFilter>().firstOrNull()
        statuses?.includedStatuses()?.takeIf { it.isNotEmpty() }?.let {
            addQueryParameter("status", it.joinToString(","))
        }
        statuses?.excludedStatuses()?.takeIf { it.isNotEmpty() }?.let {
            addQueryParameter("status_exclude", it.joinToString(","))
        }

        val groups = filters.filterIsInstance<TagGroup>()
        val included = groups.flatMap { it.includedIds() }.distinct().toMutableList()
        val excluded = groups.flatMap { it.excludedIds() }.distinct().toMutableList()
        when (val explicit = filters.filterIsInstance<ExplicitFilter>().firstOrNull()?.value()) {
            "safe" -> excluded.addAll(EXPLICIT_GENRE_IDS)
            "9", "49", "12" -> included.add(explicit.toInt())
            else -> excluded.addAll(defaultContentRatingExclusions())
        }
        included.distinct().takeIf { it.isNotEmpty() }?.let {
            addQueryParameter("genres", it.joinToString(","))
        }
        excluded.distinct().takeIf { it.isNotEmpty() }?.let {
            addQueryParameter("genres_exclude", it.joinToString(","))
        }

        filters.filterIsInstance<MagazineFilter>().firstOrNull()?.selectedId()?.let {
            addQueryParameter("magazines", it.toString())
        }

        val year = filters.filterIsInstance<YearFilter>().firstOrNull()?.state
            ?.trim()?.takeIf { it.matches(Regex("\\d{4}")) }
        if (year != null) {
            addQueryParameter("year", year)
        } else {
            filters.filterIsInstance<MinYearFilter>().firstOrNull()?.state
                ?.trim()?.takeIf { it.matches(Regex("\\d{4}")) }?.let { addQueryParameter("min_year", it) }
            filters.filterIsInstance<MaxYearFilter>().firstOrNull()?.state
                ?.trim()?.takeIf { it.matches(Regex("\\d{4}")) }?.let { addQueryParameter("max_year", it) }
        }

        if (authorIds.isNotEmpty()) addQueryParameter("authors", authorIds.joinToString(","))
        val sort = filters.filterIsInstance<SortFilter>().firstOrNull() ?: SortFilter()
        addQueryParameter("order_by", sort.orderBy())
        addQueryParameter("sort", sort.direction())
        return this
    }

    private fun defaultContentRatingExclusions(): List<Int> {
        val selected = preferences.getStringSet(PREF_CONTENT_RATING, setOf("safe")) ?: setOf("safe")
        val excluded = mutableListOf<Int>()
        if ("erotica" !in selected) excluded.addAll(listOf(9, 49))
        if ("hentai" !in selected) excluded.add(HENTAI_ID)
        if ("safe" in selected && selected.size == 1) return EXPLICIT_GENRE_IDS
        return excluded.distinct()
    }

    private fun HttpUrl.Builder.applyDefaultContentRating(): HttpUrl.Builder {
        defaultContentRatingExclusions().takeIf { it.isNotEmpty() }?.let {
            addQueryParameter("genres_exclude", it.joinToString(","))
        }
        return this
    }

    private suspend fun fetchAdaptedSearchPage(
        page: Int,
        adapted: String,
        query: String,
        authorIds: List<Int>,
        filters: FilterList,
        selectedLetter: String? = null,
    ): MangasPage {
        val wanted = page * PAGE_SIZE + 1
        val matches = mutableListOf<JSONObject>()
        var apiPage = 1
        var apiHasNext = true

        while (apiHasNext && matches.size < wanted && apiPage <= MAX_ADAPTED_SEARCH_PAGES) {
            val url = apiUrl("manga", "adapted")
                .addQueryParameter("filter", adapted)
                .addQueryParameter("page", apiPage.toString())
                .addQueryParameter("limit", ADAPTED_PAGE_SIZE.toString())
                .apply { applyCommonFilters(filters, emptyList()) }
                .build()
            val root = fetchJson(url) ?: break
            val data = root.optJSONArray("data") ?: JSONArray()
            for (index in 0 until data.length()) {
                val item = data.optJSONObject(index) ?: continue
                if (query.isNotBlank() && !matchesTitleQuery(item, query)) continue
                if (authorIds.isNotEmpty() && !matchesAuthorIds(item, authorIds)) continue
                if (selectedLetter != null && !matchesTitleLetter(item, selectedLetter)) continue
                matches += item
                if (matches.size >= wanted) break
            }
            apiHasNext = root.optJSONObject("pagination")?.optBoolean("has_next_page", false) ?: false
            apiPage++
            if (apiHasNext && matches.size < wanted) delay(API_REQUEST_DELAY)
        }

        val start = (page - 1) * PAGE_SIZE
        return MangasPage(
            matches.drop(start).take(PAGE_SIZE).mapNotNull(::parseManga),
            matches.size > start + PAGE_SIZE || apiHasNext,
        )
    }

    private suspend fun findExactAuthorIds(name: String): List<Int> {
        val url = apiUrl("people")
            .addQueryParameter("q", name)
            .addQueryParameter("credit", "author")
            .addQueryParameter("limit", "100")
            .build()
        val data = fetchJson(url)?.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (index in 0 until data.length()) {
                val person = data.optJSONObject(index) ?: continue
                if (person.optNullableString("name") == name) {
                    val id = person.optInt("mal_id", 0)
                    if (id > 0) add(id)
                }
            }
        }.distinct()
    }

    private suspend fun fetchMangaPage(url: HttpUrl): MangasPage {
        val root = fetchJson(url) ?: return MangasPage(emptyList(), false)
        val data = root.optJSONArray("data") ?: JSONArray()
        val mangas = buildList {
            for (index in 0 until data.length()) {
                val item = data.optJSONObject(index) ?: continue
                parseManga(item)?.let(::add)
            }
        }
        val hasNext = root.optJSONObject("pagination")?.optBoolean("has_next_page", false) ?: false
        return MangasPage(mangas, hasNext)
    }

    private suspend fun fetchMangaDetails(manga: SManga): SManga {
        val id = manga.url.substringAfterLast('/').toIntOrNull() ?: return manga
        val root = fetchJson(apiUrl("manga", id.toString(), "full").build()) ?: return manga
        val data = root.optJSONObject("data") ?: return manga

        val preferredTitle = data.optNullableString("title_japanese")
            ?: data.optNullableString("title")
            ?: manga.title
        val missingSynopsis = data.optNullableString("synopsis").isNullOrBlank()
        val useLatestVolumeCover = preferences.getString(PREF_COVER_VOLUME, "first") == "latest"
        val mdMatch = if (missingSynopsis || useLatestVolumeCover) findMangaDexMatch(data, preferredTitle) else null
        val volumeCover = if (useLatestVolumeCover && mdMatch != null) findMangaDexVolumeCover(mdMatch) else null

        return parseManga(
            data = data,
            initialized = true,
            synopsisOverride = mdMatch?.description,
            coverOverride = volumeCover,
        ) ?: manga
    }

    private fun parseManga(
        data: JSONObject,
        initialized: Boolean = false,
        synopsisOverride: String? = null,
        coverOverride: String? = null,
    ): SManga? {
        val id = data.optInt("mal_id", 0)
        if (id <= 0) return null

        val defaultTitle = data.optNullableString("title").orEmpty()
        val japaneseTitle = data.optNullableString("title_japanese")
        val englishTitle = data.optNullableString("title_english")
        val title = when (preferences.getString(PREF_TITLE_LANGUAGE, "japanese")) {
            "english" -> englishTitle ?: japaneseTitle ?: defaultTitle
            "default" -> defaultTitle.ifBlank { japaneseTitle.orEmpty() }
            else -> japaneseTitle ?: defaultTitle
        }.ifBlank { defaultTitle }
        if (title.isBlank()) return null

        val altTitles = buildList {
            addIfPresent(defaultTitle)
            addIfPresent(japaneseTitle)
            addIfPresent(englishTitle)
            val synonyms = data.optJSONArray("title_synonyms")
            if (synonyms != null) {
                for (index in 0 until synonyms.length()) addIfPresent(synonyms.optString(index))
            }
            val titleEntries = data.optJSONArray("titles")
            if (titleEntries != null) {
                for (index in 0 until titleEntries.length()) {
                    addIfPresent(titleEntries.optJSONObject(index)?.optNullableString("title"))
                }
            }
        }.distinct().filterNot { it == title }

        val roles = parseAuthorRoles(data.optJSONArray("authors"))
        val type = data.optNullableString("type") ?: "Unknown"
        val volumes = if (data.isNull("volumes")) "Unknown" else data.optInt("volumes").toString()
        val chapters = if (data.isNull("chapters")) "Unknown" else data.optInt("chapters").toString()
        val statusText = data.optNullableString("status") ?: "Unknown"
        val published = publicationRange(data.optJSONObject("published")) ?: "Unknown"
        val score = if (data.isNull("score")) null else data.optDouble("score").takeIf { it > 0.0 }
        val scoreText = score?.let { String.format(Locale.US, "%.2f/10", it) } ?: "N/A"

        val genres = data.optJSONArray("genres").toRefNames()
        val themes = data.optJSONArray("themes").toRefNames()
        val demographics = data.optJSONArray("demographics").toRefNames()
        val serializations = data.optJSONArray("serializations").toRefNames()
        val tags = (genres + themes + demographics).distinct()
        val extraInfo = buildList {
            add(SManga.ExtraInfo("Type", type))
            add(SManga.ExtraInfo("Volumes", volumes))
            add(SManga.ExtraInfo("Chapters", chapters))
            add(SManga.ExtraInfo("Status", statusText))
            add(SManga.ExtraInfo("Published", published))
            add(SManga.ExtraInfo("Genres", genres))
            add(SManga.ExtraInfo("Themes", themes))
            add(SManga.ExtraInfo("Demographic", demographics))
            add(SManga.ExtraInfo("Serialization", serializations))
            if (roles.story.isNotEmpty()) add(SManga.ExtraInfo("Authors (Story)", roles.story))
            if (roles.art.isNotEmpty()) add(SManga.ExtraInfo("Authors (Art)", roles.art))
            add(SManga.ExtraInfo("MAL Rating", scoreText))
        }

        val lowerGenres = genres.map { it.lowercase(Locale.ROOT) }
        val contentRating = when {
            lowerGenres.any { it == "hentai" || it == "erotica" } -> SManga.ContentRating.Adults
            lowerGenres.any { it == "ecchi" } -> SManga.ContentRating.Mature
            else -> SManga.ContentRating.Everyone
        }
        val originalLanguage = when (type.lowercase(Locale.ROOT)) {
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> "ja"
        }
        val synopsis = data.optNullableString("synopsis")?.takeIf { it.isNotBlank() }
            ?: synopsisOverride?.takeIf { it.isNotBlank() }

        return SManga(
            url = id.toString(),
            title = title,
            altTitles = altTitles,
            thumbnailUrl = coverOverride ?: malCoverUrl(data),
            author = roles.story.takeIf { it.isNotEmpty() }?.joinToString(", "),
            artist = roles.art.takeIf { it.isNotEmpty() }?.joinToString(", "),
            status = parseStatus(statusText),
            originalLanguage = originalLanguage,
            contentRating = contentRating,
            rating = SManga.Rating.of(score, 10),
            description = synopsis,
            genres = tags,
            externalLinks = listOf(SManga.ExternalLink("MyAnimeList", MAL_MANGA_URL + "/" + id)),
            extraInfo = extraInfo,
            initialized = initialized,
        )
    }

    private data class AuthorRoles(val story: List<String>, val art: List<String>)

    private fun parseAuthorRoles(authors: JSONArray?): AuthorRoles {
        val story = mutableListOf<String>()
        val art = mutableListOf<String>()
        if (authors != null) {
            for (index in 0 until authors.length()) {
                val item = authors.optJSONObject(index) ?: continue
                val name = item.optNullableString("name") ?: continue
                val role = item.optNullableString("role").orEmpty().lowercase(Locale.ROOT)
                when {
                    role.contains("story") && role.contains("art") -> {
                        story += name
                        art += name
                    }
                    role.contains("story") -> story += name
                    role.contains("art") -> art += name
                }
            }
        }
        return AuthorRoles(story.distinct(), art.distinct())
    }

    private fun publicationRange(published: JSONObject?): String? {
        if (published == null) return null
        published.optNullableString("string")?.let { return it }
        val prop = published.optJSONObject("prop")
        val from = formatDateParts(prop?.optJSONObject("from")) ?: published.optNullableString("from")
        val to = formatDateParts(prop?.optJSONObject("to")) ?: published.optNullableString("to")
        if (from == null && to == null) return null
        return (from ?: "?") + " to " + (to ?: "?")
    }

    private fun formatDateParts(parts: JSONObject?): String? {
        if (parts == null) return null
        val year = parts.optInt("year", 0).takeIf { it > 0 } ?: return null
        val month = parts.optInt("month", 0).takeIf { it in 1..12 }
        val day = parts.optInt("day", 0).takeIf { it in 1..31 }
        return when {
            month != null && day != null -> String.format(
                Locale.US, "%s %d, %d",
                java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.SHORT, Locale.US), day, year,
            )
            month != null -> String.format(
                Locale.US, "%s %d",
                java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.SHORT, Locale.US), year,
            )
            else -> year.toString()
        }
    }

    private fun parseStatus(status: String): SManga.Status = when (status.lowercase(Locale.ROOT)) {
        "publishing" -> SManga.Status.ONGOING
        "finished" -> SManga.Status.COMPLETED
        "on hiatus" -> SManga.Status.ON_HIATUS
        "discontinued" -> SManga.Status.CANCELLED
        "not yet published", "upcoming" -> SManga.Status.UPCOMING
        else -> SManga.Status.UNKNOWN
    }

    private fun JSONArray?.toRefNames(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                val name = optJSONObject(index)?.optNullableString("name")
                if (!name.isNullOrBlank()) add(name)
            }
        }.distinct()
    }

    private fun malCoverUrl(data: JSONObject): String? {
        val images = data.optJSONObject("images")
        val image = images?.optJSONObject("webp") ?: images?.optJSONObject("jpg") ?: return null
        return when (preferences.getString(PREF_COVER_QUALITY, "medium")) {
            "low" -> image.optNullableString("small_image_url") ?: image.optNullableString("image_url")
            "high" -> image.optNullableString("large_image_url") ?: image.optNullableString("image_url")
            else -> image.optNullableString("image_url") ?: image.optNullableString("large_image_url")
        }
    }

    private data class MangaDexMatch(val id: String, val description: String?)

    private suspend fun findMangaDexMatch(mal: JSONObject, preferredTitle: String): MangaDexMatch? {
        val expectedTitles = buildList {
            addIfPresent(preferredTitle)
            addIfPresent(mal.optNullableString("title"))
            addIfPresent(mal.optNullableString("title_japanese"))
            addIfPresent(mal.optNullableString("title_english"))
            val synonyms = mal.optJSONArray("title_synonyms")
            if (synonyms != null) {
                for (index in 0 until synonyms.length()) addIfPresent(synonyms.optString(index))
            }
        }.distinct()
        if (expectedTitles.isEmpty()) return null

        val url = HttpUrl.Builder()
            .scheme("https")
            .host("api.mangadex.org")
            .addPathSegment("manga")
            .addQueryParameter("title", preferredTitle)
            .addQueryParameter("limit", "10")
            .addQueryParameter("includes[]", "author")
            .addQueryParameter("includes[]", "artist")
            .addQueryParameter("contentRating[]", "safe")
            .addQueryParameter("contentRating[]", "suggestive")
            .addQueryParameter("contentRating[]", "erotica")
            .addQueryParameter("contentRating[]", "pornographic")
            .build()
        val data = fetchJson(url)?.optJSONArray("data") ?: return null
        val malAuthors = parseAuthorRoles(mal.optJSONArray("authors")).let { it.story + it.art }.distinct()

        for (index in 0 until data.length()) {
            val candidate = data.optJSONObject(index) ?: continue
            val attributes = candidate.optJSONObject("attributes") ?: continue
            val titles = mutableListOf<String>()
            val titleMap = attributes.optJSONObject("title")
            if (titleMap != null) {
                val keys = titleMap.keys()
                while (keys.hasNext()) titleMap.optNullableString(keys.next())?.let(titles::add)
            }
            val altTitles = attributes.optJSONArray("altTitles")
            if (altTitles != null) {
                for (altIndex in 0 until altTitles.length()) {
                    val alt = altTitles.optJSONObject(altIndex) ?: continue
                    val keys = alt.keys()
                    while (keys.hasNext()) alt.optNullableString(keys.next())?.let(titles::add)
                }
            }
            if (titles.none { candidateTitle ->
                    expectedTitles.any { it.trim().equals(candidateTitle.trim(), ignoreCase = true) }
                }
            ) continue

            val candidateAuthors = mutableListOf<String>()
            val relationships = candidate.optJSONArray("relationships") ?: JSONArray()
            for (relIndex in 0 until relationships.length()) {
                val relation = relationships.optJSONObject(relIndex) ?: continue
                if (relation.optNullableString("type") == "author" || relation.optNullableString("type") == "artist") {
                    relation.optJSONObject("attributes")?.optNullableString("name")?.let(candidateAuthors::add)
                }
            }
            if (malAuthors.isNotEmpty() && candidateAuthors.none { mdName ->
                    malAuthors.any { authorTokenKey(it) == authorTokenKey(mdName) }
                }
            ) continue

            val id = candidate.optNullableString("id") ?: continue
            val description = attributes.optJSONObject("description")?.let {
                it.optNullableString("en") ?: it.optNullableString("ja") ?: it.firstStringValue()
            }
            return MangaDexMatch(id, description)
        }
        return null
    }

    private suspend fun findMangaDexVolumeCover(match: MangaDexMatch): String? {
        val quality = preferences.getString(PREF_COVER_QUALITY, "medium")
        val cacheKey = "md_cover_latest_" + match.id + "_" + quality
        preferences.getString(cacheKey, null)?.let { return it }

        val url = HttpUrl.Builder()
            .scheme("https")
            .host("api.mangadex.org")
            .addPathSegment("cover")
            .addQueryParameter("manga[]", match.id)
            .addQueryParameter("limit", "100")
            .addQueryParameter("order[volume]", "desc")
            .build()
        val data = fetchJson(url)?.optJSONArray("data") ?: return null
        val covers = buildList {
            for (index in 0 until data.length()) {
                val item = data.optJSONObject(index) ?: continue
                val attributes = item.optJSONObject("attributes") ?: continue
                val volume = attributes.optNullableString("volume") ?: continue
                val fileName = attributes.optNullableString("fileName") ?: continue
                add(VolumeCover(volume, fileName, attributes.optNullableString("locale").orEmpty()))
            }
        }
        if (covers.isEmpty()) return null

        val volume = covers.mapNotNull { cover ->
            cover.volume.toBigDecimalOrNull()?.let { cover.volume to it }
        }.maxByOrNull { it.second }?.first ?: return null

        val selected = covers.filter { sameVolume(it.volume, volume) }
            .sortedBy { localePriority(it.locale) }.firstOrNull() ?: return null
        val original = "https://uploads.mangadex.org/covers/" + match.id + "/" + selected.fileName
        val result = when (quality) {
            "low" -> original + ".256.jpg"
            "medium" -> original + ".512.jpg"
            else -> original
        }
        preferences.edit().putString(cacheKey, result).apply()
        return result
    }

    private data class VolumeCover(val volume: String, val fileName: String, val locale: String)

    private fun localePriority(locale: String): Int = when (locale) {
        "ja" -> 0
        "en" -> 1
        else -> 2
    }

    private fun sameVolume(left: String, right: String): Boolean {
        val a: BigDecimal? = left.toBigDecimalOrNull()
        val b: BigDecimal? = right.toBigDecimalOrNull()
        return if (a != null && b != null) a.compareTo(b) == 0 else left == right
    }

    private fun authorTokenKey(name: String): String = name.lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotBlank() }
        .sorted()
        .joinToString(" ")

    private fun matchesTitleQuery(item: JSONObject, query: String): Boolean {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isBlank()) return true
        val values = mutableListOf<String>()
        item.optNullableString("title")?.let(values::add)
        item.optNullableString("title_english")?.let(values::add)
        item.optNullableString("title_japanese")?.let(values::add)
        val synonyms = item.optJSONArray("title_synonyms")
        if (synonyms != null) for (index in 0 until synonyms.length()) values += synonyms.optString(index)
        return values.any { it.lowercase(Locale.ROOT).contains(needle) }
    }

    private fun matchesTitleLetter(item: JSONObject, letter: String): Boolean {
        val title = item.optNullableString("title")?.trimStart().orEmpty()
        val first = title.firstOrNull() ?: return false
        return if (letter == "#") {
            !first.uppercaseChar().isLetter() || (first !in 'A'..'Z' && first !in 'a'..'z')
        } else {
            title.startsWith(letter, ignoreCase = true)
        }
    }

    private fun matchesAuthorIds(item: JSONObject, authorIds: List<Int>): Boolean {
        val authors = item.optJSONArray("authors") ?: return false
        for (index in 0 until authors.length()) {
            if (authors.optJSONObject(index)?.optInt("mal_id", 0) in authorIds) return true
        }
        return false
    }

    private suspend fun fetchJson(url: HttpUrl): JSONObject? {
        val response = client.get(url.toString(), Fetch.XHR)
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful || body.isBlank()) return null
        return runCatching { JSONObject(body) }.getOrNull()
    }

    private fun apiUrl(vararg path: String): HttpUrl.Builder = HttpUrl.Builder()
        .scheme("https")
        .host("api.tenrai.org")
        .addPathSegment("v1")
        .apply { path.forEach(::addPathSegment) }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JSONObject.firstStringValue(): String? {
        val keys = keys()
        while (keys.hasNext()) optNullableString(keys.next())?.let { return it }
        return null
    }

    private fun MutableList<String>.addIfPresent(value: String?) {
        if (!value.isNullOrBlank()) add(value)
    }

    private companion object {
        const val MAL_MANGA_URL = "https://myanimelist.net/manga"
        val MAL_HOSTS = setOf("myanimelist.net", "www.myanimelist.net")
        const val PAGE_SIZE = 25
        const val ADAPTED_PAGE_SIZE = 100
        const val MAX_ADAPTED_SEARCH_PAGES = 100
        const val MAX_MAGAZINE_PAGES = 100
        const val API_REQUEST_DELAY = 260L
        const val PREF_TITLE_LANGUAGE = "mal_manga_title_language"
        const val PREF_CONTENT_RATING = "mal_manga_content_rating_multi"
        const val PREF_COVER_VOLUME = "mal_manga_cover_volume"
        const val PREF_COVER_QUALITY = "mal_manga_cover_quality"
        const val HENTAI_ID = 12
        val EXPLICIT_GENRE_IDS = listOf(9, 49, 12)
    }
}
