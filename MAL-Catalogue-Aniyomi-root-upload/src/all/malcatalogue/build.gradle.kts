import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

yuzono {
    name = "MyAnimeList Catalogue"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    // Uses the AniSource API (extensions-lib 16). Aniyomi 0.18.2.1
    // supports extensions-lib v17 and should accept v16 extensions.
    libVersion = "16"

    source {
        name = "MyAnimeList Catalogue"
        lang = "all"
        baseUrl = "https://myanimelist.net"
    }
}
