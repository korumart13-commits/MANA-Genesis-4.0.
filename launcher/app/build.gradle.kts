import java.io.File
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URL
import java.security.MessageDigest
import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

android {
    namespace = "com.mana.launcher"
    compileSdk = 36
    ndkVersion = "27.2.12479018"
    defaultConfig {
        applicationId = "com.mana.launcher"
        minSdk = 29
        targetSdk = 36
        versionCode = 9
        versionName = "4.0.8"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += setOf("arm64-v8a", "x86_64") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true; compose = true; aidl = true }
    sourceSets {
        getByName("main") {
            aidl.srcDir("../../system/mana/interfaces/src")
            assets.srcDir(layout.buildDirectory.dir("generated/manaVoiceAssets"))
            assets.srcDir(layout.buildDirectory.dir("generated/manaMinecraftAssets"))
            assets.srcDir(layout.buildDirectory.dir("generated/manaQwenAssets"))
        }
    }
    androidResources { noCompress += setOf("onnx", "gguf") }
    // The pinned Qwen3 GGUF is embedded in the APK and copied to app-private storage on first boot.
    // No model download or separate archive is required after installation.
    externalNativeBuild {
        cmake {
            path = file("../../os/native/llama-jni/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.11.00"))
    implementation(project(":core"))
    implementation(project(":brain"))
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-android:2.10.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")
    implementation("io.github.sceneview:sceneview:4.18.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-service:2.10.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
}


// Bundles the Russian Piper voice into the APK so speech works offline from first launch.
// The upstream sherpa-onnx release archive is pinned by its published GitHub SHA-256 digest.
val prepareManaOfflineVoice by tasks.registering {
    val archive = layout.buildDirectory.file("downloads/vits-piper-ru_RU-irina-medium.tar.bz2")
    val unpackDir = layout.buildDirectory.dir("tmp/mana-offline-voice")
    val generatedAssets = layout.buildDirectory.dir("generated/manaVoiceAssets")
    outputs.dir(generatedAssets)
    doLast {
        val archiveFile = archive.get().asFile
        archiveFile.parentFile.mkdirs()
        if (!archiveFile.isFile) {
            URL("https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-irina-medium.tar.bz2")
                .openStream().use { input -> archiveFile.outputStream().use { output -> input.copyTo(output) } }
        }
        val archiveDigest = MessageDigest.getInstance("SHA-256")
        val actualArchiveSha256 = archiveFile.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                archiveDigest.update(buffer, 0, count)
            }
            archiveDigest.digest().joinToString("") { "%02x".format(it) }
        }
        check(actualArchiveSha256 == "1fc0f54e5e084fe287c07909f2f6e0ba6d857864cf800e3ab80286a4e8233008") {
            "Pinned sherpa-onnx Piper archive SHA-256 mismatch: $actualArchiveSha256"
        }
        val unpack = unpackDir.get().asFile
        project.delete(unpack)
        unpack.mkdirs()
        ant.withGroovyBuilder {
            "untar"("src" to archiveFile, "dest" to unpack, "compression" to "bzip2")
        }
        val model = unpack.walkTopDown().firstOrNull { it.isFile && it.name == "ru_RU-irina-medium.onnx" }
            ?: error("Russian Piper ONNX voice model is missing from the pinned archive")
        check(model.length() in 50_000_000L..80_000_000L) {
            "Russian Piper model has an unexpected size: ${model.length()} bytes"
        }
        val voiceDir = model.parentFile
        check(File(voiceDir, "tokens.txt").isFile && File(voiceDir, "espeak-ng-data").isDirectory) {
            "Russian Piper model archive is missing tokens or eSpeak language data"
        }
        val target = generatedAssets.get().dir("mana_voice").asFile
        project.delete(target)
        target.mkdirs()
        project.copy { from(voiceDir); into(target) }
    }
}
tasks.named("preBuild").configure { dependsOn(prepareManaOfflineVoice) }


// Package the repository-owned Bedrock behavior pack into the Android app assets.
// Android exports it through MediaStore and hands it to Minecraft's normal import flow.
val prepareManaMinecraftPack by tasks.registering {
    val companionSource = file("../../game/minecraft-bedrock/MANA_Companion_BP")
    val generatedAssets = layout.buildDirectory.dir("generated/manaMinecraftAssets/mana_minecraft")
    inputs.dir(companionSource)
    outputs.dir(generatedAssets)
    doLast {
        check(File(companionSource, "manifest.json").isFile) {
            "MANA Bedrock companion manifest is missing"
        }
        check(File(companionSource, "scripts/main.js").isFile) {
            "MANA Bedrock companion script is missing"
        }
        val destination = generatedAssets.get().asFile
        project.delete(destination)
        check(destination.mkdirs()) { "Cannot create generated MANA Minecraft asset directory" }
        val archive = File(destination, "MANA_Companion_BP.mcpack")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(archive))).use { zip ->
            companionSource.walkTopDown()
                .filter { it.isFile }
                .sortedBy { it.relativeTo(companionSource).invariantSeparatorsPath }
                .forEach { source ->
                    val entryName = source.relativeTo(companionSource).invariantSeparatorsPath
                    zip.putNextEntry(ZipEntry(entryName))
                    source.inputStream().use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                }
        }
        check(archive.isFile && archive.length() > 0L) {
            "MANA Bedrock companion archive was not generated"
        }
    }
}
tasks.named("preBuild").configure { dependsOn(prepareManaMinecraftPack) }

/**
 * Downloads the exact pinned Qwen3 1.7B Q4_K_M model during CI/build and embeds it
 * in the APK. The application never fetches model weights from the network.
 */
val prepareManaOfflineQwen by tasks.registering {
    val modelName = "Qwen_Qwen3-1.7B-Q4_K_M.gguf"
    val modelUrl = "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_K_M.gguf"
    val expectedSha256 = "72c5c3cb38fa32d5256e2fe30d03e7a64c6c79e668ad84057e3bd66e250b24fb"
    val downloadedModel = layout.buildDirectory.file("downloads/$modelName")
    val generatedAssets = layout.buildDirectory.dir("generated/manaQwenAssets")
    outputs.dir(generatedAssets)
    doLast {
        val model = downloadedModel.get().asFile
        model.parentFile.mkdirs()
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (!model.isFile || sha256(model) != expectedSha256) {
            model.delete()
            val connection = URL(modelUrl).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 30_000
            connection.readTimeout = 180_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("User-Agent", "MANA-XZ-Offline-Build/4.0")
            try {
                check(connection.responseCode == 200) { "Qwen3 model host returned HTTP ${connection.responseCode}" }
                check(connection.url.protocol == "https") { "Qwen3 model redirected away from HTTPS" }
                connection.inputStream.use { input -> model.outputStream().buffered().use { output -> input.copyTo(output, 1024 * 1024) } }
            } finally {
                connection.disconnect()
            }
        }
        check(model.length() in 1_000_000_000L..1_500_000_000L) {
            "Pinned Qwen3 model has an unexpected size: ${model.length()} bytes"
        }
        check(sha256(model) == expectedSha256) { "Pinned Qwen3 model SHA-256 mismatch" }
        val destination = File(generatedAssets.get().asFile, "mana/models")
        destination.mkdirs()
        model.copyTo(File(destination, modelName), overwrite = true)
        println("Embedded verified Qwen3 model: ${model.length()} bytes")
    }
}
tasks.named("preBuild").configure { dependsOn(prepareManaOfflineQwen) }

