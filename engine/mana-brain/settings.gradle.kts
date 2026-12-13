pluginManagement {
    plugins { id("org.jetbrains.kotlin.jvm") version "2.4.0" }
    repositories { gradlePluginPortal(); mavenCentral(); google() }
}
dependencyResolutionManagement {
    repositories { mavenCentral() }
}
rootProject.name = "mana-brain-engine"
