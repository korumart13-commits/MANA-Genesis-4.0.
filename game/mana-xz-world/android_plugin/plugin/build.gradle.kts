plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.mana.gamebrain"
    compileSdk = 36
    ndkVersion = "27.2.12479018"
    buildFeatures { buildConfig = true }
    defaultConfig {
        minSdk = 31
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild { cmake { cppFlags += "-std=c++17" } }
        manifestPlaceholders["godotPluginName"] = "MANAInGameBrain"
        manifestPlaceholders["godotPluginPackageName"] = "com.mana.gamebrain"
        buildConfigField("String", "GODOT_PLUGIN_NAME", "\"MANAInGameBrain\"")
        setProperty("archivesBaseName", "MANAInGameBrain")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    externalNativeBuild { cmake { path = file("../../../os/native/llama-jni/CMakeLists.txt"); version = "3.22.1" } }
}
dependencies {
    implementation(project(":mana-brain"))
    implementation(project(":core"))
    implementation("org.godotengine:godot:4.3.0.stable")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
