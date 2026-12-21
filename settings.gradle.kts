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
        maven { url = uri("https://maven.google.com") }
    }
}

rootProject.name = "AADrive"
include(":app")
include(":protocol")
