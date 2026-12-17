pluginManagement {
    repositories {
        google()
        // Google-hosted Maven Central mirror first: avoids transient Maven Central 429 failures.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Keep the mirror before Maven Central so Gradle can resolve artifacts without hitting rate limits.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
}
rootProject.name = "ManaNativeWorld"
include(":app", ":mana-brain", ":core")
project(":core").projectDir = file("../../os/core")
project(":mana-brain").projectDir = file("../../engine/mana-brain")
