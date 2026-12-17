plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.mana.nativeworld"
    compileSdk = 36
    buildFeatures { aidl = true }
    sourceSets { getByName("main") { aidl.srcDir("../../../system/mana/interfaces/src") } }
    ndkVersion = "27.2.12479018"
    defaultConfig {
        applicationId = "com.mana.virtualworld"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.3.0-offline-gguf"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild { cmake { cppFlags += "-std=c++17" } }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    androidResources { noCompress += "gguf" }
    externalNativeBuild { cmake { path = file("../../../os/native/llama-jni/CMakeLists.txt"); version = "3.22.1" } }
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
dependencies {
    implementation(project(":mana-brain"))
    implementation(project(":core"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.filament:filament-android:1.70.0")
    implementation("com.google.android.filament:gltfio-android:1.70.0")
    implementation("com.google.android.filament:filament-utils-android:1.70.0")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    testImplementation("junit:junit:4.13.2")
}
