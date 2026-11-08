import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

yuzono {
    name = "TVP VOD"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "16"

    source {
        lang = "pl"
        baseUrl = "https://vod.tvp.pl"
    }
}

dependencies {
    implementation(project(":lib:playlistutils"))
}
