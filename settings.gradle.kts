pluginManagement {
    repositories {
        google()
        // Maven Central only, deliberately: CI runners are Azure-hosted and
        // repo.maven.apache.org rate-limits them (HTTP 429), which failed the
        // build twice. Google's mirror serves the same artifacts without it.
        maven { url = uri("https://maven.google.com") }
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        // Central's 429s on CI runners are intermittent (not every run), so
        // keep it available as last resort -- some artifacts (kotlin-bom,
        // kotlin-stdlib, material transitive deps) exist only there.
        mavenCentral()
    }
}

rootProject.name = "AADrive"
include(":app")
include(":protocol")
