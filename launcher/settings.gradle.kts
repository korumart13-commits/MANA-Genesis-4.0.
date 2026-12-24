pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "MANA-Launcher"
include(":app", ":core", ":brain")
include(":mana-voice")
project(":mana-voice").projectDir = file("../mana-voice/app")
project(":core").projectDir = file("../os/core")
project(":brain").projectDir = file("../engine/mana-brain")
