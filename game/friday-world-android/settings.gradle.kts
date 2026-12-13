pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "FridayWorldNative"
include(":app", ":mana-brain")
project(":mana-brain").projectDir = file("../../engine/mana-brain")
