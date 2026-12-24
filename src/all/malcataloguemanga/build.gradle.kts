import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MyAnimeList"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "MyAnimeList"
        lang = "all"
        baseUrl = "https://myanimelist.net"
    }
}
