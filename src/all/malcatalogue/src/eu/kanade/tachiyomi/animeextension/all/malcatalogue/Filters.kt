package eu.kanade.tachiyomi.animeextension.all.malcatalogue

import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList

internal data class MalTag(val id: Int, val label: String)

internal class TagFilter(val tag: MalTag) : AnimeFilter.TriState(tag.label)

internal class TagGroup(name: String, tags: List<MalTag>) :
    AnimeFilter.Group<TagFilter>(name, tags.map(::TagFilter)) {
    fun includedIds(): List<Int> = state.filter { it.isIncluded() }.map { it.tag.id }
    fun excludedIds(): List<Int> = state.filter { it.isExcluded() }.map { it.tag.id }
}

internal class TypeFilter : AnimeFilter.Group<TypeOption>(
    "Anime type",
    TYPES.map { TypeOption(it.first, it.second) },
) {
    fun included(): List<String> = state.filter { it.isIncluded() }.map { it.value }
    fun excluded(): List<String> = state.filter { it.isExcluded() }.map { it.value }
}

internal class TypeOption(label: String, val value: String) : AnimeFilter.TriState(label)

internal class MatchFilter : AnimeFilter.Select<String>(
    "Genre matching",
    arrayOf("All selected genres"),
)

internal class SeasonFilter : AnimeFilter.Select<String>(
    "Season",
    arrayOf("Any season", "Winter", "Spring", "Summer", "Fall"),
) {
    fun value(): String? = arrayOf(null, "winter", "spring", "summer", "fall").getOrNull(state)
}

internal class LetterFilter : AnimeFilter.Select<String>(
    "Title Starts With",
    (listOf("All", "#") + ('A'..'Z').map(Char::toString)).toTypedArray(),
) {
    fun value(): String? = when (state) {
        0 -> null
        1 -> "#"
        else -> ('A'..'Z').toList().getOrNull(state - 2)?.toString()
    }
}

internal class SortFilter : AnimeFilter.Sort(
    "Sort by",
    arrayOf("Popularity", "Latest", "Rating", "Alphabetically", "Release date"),
    AnimeFilter.Sort.Selection(0, false),
) {
    private val selection: AnimeFilter.Sort.Selection
        get() = state ?: AnimeFilter.Sort.Selection(0, false)

    fun orderBy(): String = when (selection.index) {
        0 -> "popularity"
        1 -> "added"
        2 -> "score"
        3 -> "title"
        else -> "start_date"
    }

    fun direction(): String = if (selection.ascending) "asc" else "desc"
}

internal data class StudioEntry(val id: Int, val name: String)

internal class StudioFilter(private val studios: List<StudioEntry> = emptyList()) : AnimeFilter.Select<String>(
    "Studios",
    (listOf("Any studio") + studios.map { it.name }).toTypedArray(),
    0,
) {
    fun selectedStudioId(): Int? =
        if (state <= 0) null else studios.getOrNull(state - 1)?.id
}

internal class YearFilter : AnimeFilter.Text("Year (e.g. 2024)")
internal class MinYearFilter : AnimeFilter.Text("From year")
internal class MaxYearFilter : AnimeFilter.Text("To year")

internal val GENRES = listOf(
    MalTag(1, "Action"), MalTag(2, "Adventure"), MalTag(5, "Avant Garde"),
    MalTag(46, "Award Winning"), MalTag(28, "Boys Love"), MalTag(4, "Comedy"),
    MalTag(8, "Drama"), MalTag(10, "Fantasy"), MalTag(26, "Girls Love"),
    MalTag(47, "Gourmet"), MalTag(14, "Horror"), MalTag(7, "Mystery"),
    MalTag(22, "Romance"), MalTag(24, "Sci-Fi"), MalTag(36, "Slice of Life"),
    MalTag(30, "Sports"), MalTag(37, "Supernatural"), MalTag(41, "Suspense"),
)

internal val EXPLICIT_GENRES = listOf(
    MalTag(9, "Ecchi"), MalTag(49, "Erotica"), MalTag(12, "Hentai"),
)

internal val THEMES = listOf(
    MalTag(50, "Adult Cast"), MalTag(51, "Anthropomorphic"), MalTag(52, "CGDCT"),
    MalTag(53, "Childcare"), MalTag(54, "Combat Sports"), MalTag(81, "Crossdressing"),
    MalTag(55, "Delinquents"), MalTag(39, "Detective"), MalTag(56, "Educational"),
    MalTag(57, "Gag Humor"), MalTag(58, "Gore"), MalTag(35, "Harem"),
    MalTag(59, "High Stakes Game"), MalTag(13, "Historical"), MalTag(60, "Idols (Female)"),
    MalTag(61, "Idols (Male)"), MalTag(62, "Isekai"), MalTag(63, "Iyashikei"),
    MalTag(64, "Love Polygon"), MalTag(74, "Love Status Quo"), MalTag(65, "Magical Sex Shift"),
    MalTag(66, "Mahou Shoujo"), MalTag(17, "Martial Arts"), MalTag(18, "Mecha"),
    MalTag(67, "Medical"), MalTag(38, "Military"), MalTag(19, "Music"),
    MalTag(6, "Mythology"), MalTag(68, "Organized Crime"), MalTag(69, "Otaku Culture"),
    MalTag(20, "Parody"), MalTag(70, "Performing Arts"), MalTag(71, "Pets"),
    MalTag(40, "Psychological"), MalTag(3, "Racing"), MalTag(72, "Reincarnation"),
    MalTag(73, "Reverse Harem"), MalTag(21, "Samurai"), MalTag(23, "School"),
    MalTag(75, "Showbiz"), MalTag(29, "Space"), MalTag(11, "Strategy Game"),
    MalTag(31, "Super Power"), MalTag(76, "Survival"), MalTag(77, "Team Sports"),
    MalTag(78, "Time Travel"), MalTag(82, "Urban Fantasy"), MalTag(32, "Vampire"),
    MalTag(79, "Video Game"), MalTag(83, "Villainess"), MalTag(80, "Visual Arts"),
    MalTag(48, "Workplace"),
)

internal val DEMOGRAPHICS = listOf(
    MalTag(43, "Josei"), MalTag(15, "Kids"), MalTag(42, "Seinen"),
    MalTag(25, "Shoujo"), MalTag(27, "Shounen"),
)

internal val TYPES = listOf(
    "TV" to "tv",
    "Movie" to "movie",
    "OVA" to "ova",
    "ONA" to "ona",
    "Special" to "special",
    "Music" to "music",
    "CM" to "cm",
    "PV" to "pv",
    "TV Special" to "tv_special",
)

internal fun AnimeFilterList.filterOrDefault(): AnimeFilterList =
    if (isEmpty()) AnimeFilterList(
        TypeFilter(), TagGroup("Genres", GENRES), TagGroup("Explicit genres", EXPLICIT_GENRES),
        TagGroup("Themes", THEMES), TagGroup("Demographics", DEMOGRAPHICS),
        MatchFilter(), LetterFilter(), StudioFilter(), YearFilter(), MinYearFilter(), MaxYearFilter(), SeasonFilter(), SortFilter(),
    ) else this
