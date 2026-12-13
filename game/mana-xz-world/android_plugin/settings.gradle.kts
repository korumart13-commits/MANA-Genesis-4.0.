pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    } }
rootProject.name = "ManaInGameBrain"
include(":plugin", ":mana-brain")
project(":mana-brain").projectDir = file("../../../engine/mana-brain")
