package eu.kanade.tachiyomi.extension.all.malcataloguemanga

import eu.kanade.tachiyomi.source.model.Filter

internal data class MalTag(val id: Int, val label: String)

internal class TagFilter(val tag: MalTag) : Filter.TriState(tag.label)

internal class TagGroup(
    val category: String,
    tags: List<MalTag>,
) : Filter.Group<TagFilter>(category, tags.map(::TagFilter)) {
    fun includedIds(): List<Int> = state.filter { it.isIncluded() }.map { it.tag.id }
    fun excludedIds(): List<Int> = state.filter { it.isExcluded() }.map { it.tag.id }
}

internal class TypeOption(label: String, val value: String) : Filter.TriState(label)

internal class TypeFilter : Filter.Group<TypeOption>(
    "Manga type",
    MANGA_TYPES.map { TypeOption(it.first, it.second) },
) {
    fun includedTypes(): List<String> = state.filter { it.isIncluded() }.map { it.value }
    fun excludedTypes(): List<String> = state.filter { it.isExcluded() }.map { it.value }
}

internal class StatusOption(label: String, val value: String) : Filter.TriState(label)

internal class StatusFilter : Filter.Group<StatusOption>(
    "Status",
    MANGA_STATUSES.map { StatusOption(it.first, it.second) },
) {
    fun includedStatuses(): List<String> = state.filter { it.isIncluded() }.map { it.value }
    fun excludedStatuses(): List<String> = state.filter { it.isExcluded() }.map { it.value }
}

internal class AdaptedFilter : Filter.Select<String>(
    "Adapted to Anime",
    arrayOf("Any", "All", "Airing Now", "Upcoming Anime"),
) {
    fun value(): String? = when (state) {
        1 -> "all"
        2 -> "airing"
        3 -> "upcoming"
        else -> null
    }
}

internal class ExplicitFilter : Filter.Select<String>(
    "Explicit genres",
    arrayOf("Any", "Safe", "Ecchi", "Erotica", "Hentai"),
) {
    fun value(): String? = when (state) {
        1 -> "safe"
        2 -> "9"
        3 -> "49"
        4 -> "12"
        else -> null
    }
}

internal data class MagazineEntry(val id: Int, val name: String)

internal class MagazineFilter(
    private val magazines: List<MagazineEntry> = emptyList(),
) : Filter.Select<String>(
    "Serialization magazine",
    (listOf("Any magazine") + magazines.map { it.name }).toTypedArray(),
) {
    fun selectedId(): Int? = if (state == 0) null else magazines.getOrNull(state - 1)?.id
}

internal class LetterFilter : Filter.Select<String>(
    "Title Starts With",
    (listOf("All", "#") + ('A'..'Z').map(Char::toString)).toTypedArray(),
) {
    fun value(): String? = when (state) {
        0 -> null
        1 -> "#"
        else -> ('A'..'Z').toList().getOrNull(state - 2)?.toString()
    }
}

internal class AuthorFilter : Filter.Text("Author / Artist (exact MAL name)")
internal class YearFilter : Filter.Text("Year")
internal class MinYearFilter : Filter.Text("From year")
internal class MaxYearFilter : Filter.Text("To year")

internal class SortFilter : Filter.Select<String>(
    "Sort by",
    arrayOf(
        "Alphabetical A-Z",
        "Alphabetical Z-A",
        "Popularity",
        "Rating",
        "Latest",
        "Year ascending",
        "Year descending",
    ),
    0,
) {
    fun orderBy(): String = when (state) {
        0, 1 -> "title"
        2 -> "members"
        3 -> "score"
        4 -> "mal_id"
        else -> "start_date"
    }

    fun direction(): String = when (state) {
        0, 2, 3, 4, 5 -> "asc".takeIf { state == 0 || state == 5 } ?: "desc"
        else -> "desc"
    }
}

internal val MANGA_TYPES = listOf(
    "Manga" to "manga",
    "Novel" to "novel",
    "Light Novel" to "lightnovel",
    "One-shot" to "oneshot",
    "Doujinshi" to "doujin",
    "Manhwa" to "manhwa",
    "Manhua" to "manhua",
)

internal val MANGA_STATUSES = listOf(
    "Publishing" to "publishing",
    "Finished" to "complete",
    "Not yet published" to "upcoming",
    "On Hiatus" to "hiatus",
    "Discontinued" to "discontinued",
)

internal val GENRES = listOf(
    MalTag(1, "Action"),
    MalTag(2, "Adventure"),
    MalTag(5, "Avant Garde"),
    MalTag(46, "Award Winning"),
    MalTag(28, "Boys Love"),
    MalTag(4, "Comedy"),
    MalTag(8, "Drama"),
    MalTag(10, "Fantasy"),
    MalTag(26, "Girls Love"),
    MalTag(47, "Gourmet"),
    MalTag(14, "Horror"),
    MalTag(7, "Mystery"),
    MalTag(22, "Romance"),
    MalTag(24, "Sci-Fi"),
    MalTag(36, "Slice of Life"),
    MalTag(30, "Sports"),
    MalTag(37, "Supernatural"),
    MalTag(45, "Suspense"),
)

internal val THEMES = listOf(
    MalTag(50, "Adult Cast"),
    MalTag(51, "Anthropomorphic"),
    MalTag(52, "CGDCT"),
    MalTag(53, "Childcare"),
    MalTag(54, "Combat Sports"),
    MalTag(44, "Crossdressing"),
    MalTag(55, "Delinquents"),
    MalTag(39, "Detective"),
    MalTag(56, "Educational"),
    MalTag(57, "Gag Humor"),
    MalTag(58, "Gore"),
    MalTag(35, "Harem"),
    MalTag(59, "High Stakes Game"),
    MalTag(13, "Historical"),
    MalTag(60, "Idols (Female)"),
    MalTag(61, "Idols (Male)"),
    MalTag(62, "Isekai"),
    MalTag(63, "Iyashikei"),
    MalTag(64, "Love Polygon"),
    MalTag(75, "Love Status Quo"),
    MalTag(65, "Magical Sex Shift"),
    MalTag(66, "Mahou Shoujo"),
    MalTag(17, "Martial Arts"),
    MalTag(18, "Mecha"),
    MalTag(67, "Medical"),
    MalTag(68, "Memoir"),
    MalTag(38, "Military"),
    MalTag(19, "Music"),
    MalTag(6, "Mythology"),
    MalTag(69, "Organized Crime"),
    MalTag(70, "Otaku Culture"),
    MalTag(20, "Parody"),
    MalTag(71, "Performing Arts"),
    MalTag(72, "Pets"),
    MalTag(40, "Psychological"),
    MalTag(3, "Racing"),
    MalTag(73, "Reincarnation"),
    MalTag(74, "Reverse Harem"),
    MalTag(21, "Samurai"),
    MalTag(23, "School"),
    MalTag(76, "Showbiz"),
    MalTag(29, "Space"),
    MalTag(11, "Strategy Game"),
    MalTag(31, "Super Power"),
    MalTag(77, "Survival"),
    MalTag(78, "Team Sports"),
    MalTag(79, "Time Travel"),
    MalTag(83, "Urban Fantasy"),
    MalTag(32, "Vampire"),
    MalTag(80, "Video Game"),
    MalTag(81, "Villainess"),
    MalTag(82, "Visual Arts"),
    MalTag(48, "Workplace"),
)

internal val DEMOGRAPHICS = listOf(
    MalTag(42, "Josei"),
    MalTag(15, "Kids"),
    MalTag(41, "Seinen"),
    MalTag(25, "Shoujo"),
    MalTag(27, "Shounen"),
)
