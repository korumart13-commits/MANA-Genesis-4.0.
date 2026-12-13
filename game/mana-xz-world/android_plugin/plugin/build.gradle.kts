plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.mana.gamebrain"
    compileSdk = 36
    buildFeatures { buildConfig = true }
    defaultConfig {
        minSdk = 31
        manifestPlaceholders["godotPluginName"] = "MANAInGameBrain"
        manifestPlaceholders["godotPluginPackageName"] = "com.mana.gamebrain"
        buildConfigField("String", "GODOT_PLUGIN_NAME", "\"MANAInGameBrain\"")
        setProperty("archivesBaseName", "MANAInGameBrain")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":mana-brain"))
    implementation("org.godotengine:godot:4.3.0.stable")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.17.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
