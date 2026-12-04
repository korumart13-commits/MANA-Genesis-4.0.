package com.mana.launcher

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.mana.os.core.ManaModelArtifact
import com.mana.os.core.ManaModelManagerService
import java.io.File
import java.io.FilterInputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipInputStream

/**
 * Private, checksum-verified library of owner-approved GGUF models.
 * Model weights are never executed from Downloads or directly from a network stream.
 */
class ManaGgufModelStore(context: Context) {
    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "mana/models")
    private val manager = ManaModelManagerService(modelDirectory)
    private val activePointer = File(modelDirectory, "active-model.txt")

    data class ActiveModel(
        val file: File,
        val bytes: Long,
        val sha256: String,
        val licenseId: String,
        val modelId: String = LEGACY_ACTIVE_MODEL_ID
    )

    /**
     * Installs the Qwen3 model embedded in the signed APK. This is a local asset copy,
     * not a network download. The model is activated only after exact SHA-256 verification.
     */
    fun installBundledQwen3(): ActiveModel {
        val existing = modelById(QWEN3_MODEL_ID)
        if (existing != null && ModelArtifactIntegrity.matches(
                existing.file, existing.bytes, RECOMMENDED_MODEL_SHA256, modelDirectory
            )
        ) {
            return activateModel(QWEN3_MODEL_ID)
        }

        appContext.assets.openFd(BUNDLED_QWEN3_ASSET).use { descriptor ->
            val expectedBytes = descriptor.length
            require(expectedBytes in MIN_RECOMMENDED_MODEL_BYTES..MAX_RECOMMENDED_MODEL_BYTES) {
                "Bundled Qwen3 asset has an unexpected size: $expectedBytes bytes."
            }
            val artifact = ManaModelArtifact(
                id = QWEN3_MODEL_ID,
                fileName = "mana-${RECOMMENDED_MODEL_SHA256.take(16)}.gguf",
                expectedBytes = expectedBytes,
                expectedSha256 = RECOMMENDED_MODEL_SHA256,
                licenseId = "Apache-2.0",
                licenseAccepted = true,
                maxBytes = MAX_RECOMMENDED_MODEL_BYTES
            )
            manager.install(artifact, appContext.assets.open(BUNDLED_QWEN3_ASSET))
        }
        activateModel(QWEN3_MODEL_ID)
        return verifyActiveModel()
            ?: error("Bundled Qwen3 was copied but failed final SHA-256 verification.")
    }

    fun importFromUri(uri: Uri, licenseId: String, ownerAcceptedLicense: Boolean): ActiveModel {
        require(ownerAcceptedLicense) { "Owner license confirmation is required." }
        require(licenseId.matches(LICENSE_ID_PATTERN)) {
            "Enter a short license identifier or model-card source."
        }
        val displayName = queryDisplayName(uri)
        require(displayName.substringAfterLast('.', "").equals("gguf", ignoreCase = true)) {
            "Select a GGUF model file (.gguf)."
        }

        val (expectedBytes, expectedSha256) = digestSource(uri)
        val fileName = "mana-${expectedSha256.take(16)}.gguf"
        val artifact = ManaModelArtifact(
            id = CUSTOM_MODEL_ID,
            fileName = fileName,
            expectedBytes = expectedBytes,
            expectedSha256 = expectedSha256,
            licenseId = licenseId,
            licenseAccepted = true,
            maxBytes = MAX_MODEL_BYTES
        )
        val input = appContext.contentResolver.openInputStream(uri)
            ?: error("Android could not reopen the selected GGUF document.")
        manager.install(artifact, input)
        activateModel(CUSTOM_MODEL_ID)
        return verifyActiveModel()
            ?: error("GGUF file was copied but the active model metadata failed verification.")
    }

    /** Downloads the pinned Qwen3 1.7B Q4_K_M weights (Apache-2.0) after owner confirmation. */
    fun downloadRecommendedQwen3(
        ownerAcceptedLicense: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): ActiveModel {
        require(ownerAcceptedLicense) { "Owner confirmation is required before downloading model weights." }
        return downloadPinnedModel(
            modelId = QWEN3_MODEL_ID,
            url = RECOMMENDED_MODEL_URL,
            expectedSha256 = RECOMMENDED_MODEL_SHA256,
            licenseId = "Apache-2.0",
            minimumBytes = MIN_RECOMMENDED_MODEL_BYTES,
            maximumBytes = MAX_RECOMMENDED_MODEL_BYTES,
            onProgress = onProgress
        )
    }

    /**
     * Downloads the official ggml-org Gemma 3 1B instruction-tuned Q4_K_M GGUF.
     * The owner must first accept the Gemma Terms of Use; the exact terms are shipped
     * alongside the full-engine bundle and linked in the app confirmation dialog.
     */
    fun downloadRecommendedGemma3(
        ownerAcceptedGemmaTerms: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): ActiveModel {
        require(ownerAcceptedGemmaTerms) { "Owner acceptance of the Gemma Terms is required." }
        return downloadPinnedModel(
            modelId = GEMMA3_MODEL_ID,
            url = GEMMA3_MODEL_URL,
            expectedSha256 = GEMMA3_MODEL_SHA256,
            licenseId = GEMMA3_LICENSE_ID,
            minimumBytes = MIN_GEMMA3_MODEL_BYTES,
            maximumBytes = MAX_GEMMA3_MODEL_BYTES,
            onProgress = onProgress
        )
    }

    /**
     * Full offline-capable model suite: Gemma 3 + Qwen3. The models are staged and verified
     * individually; Gemma remains the default active model after both have been installed.
     */
    fun downloadFullEngineSuite(
        ownerAcceptedGemmaTerms: Boolean,
        ownerAcceptedQwenLicense: Boolean,
        onStage: (modelName: String, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): List<ActiveModel> {
        require(ownerAcceptedGemmaTerms && ownerAcceptedQwenLicense) {
            "Both model licenses must be accepted by the owner before installation."
        }
        val gemmaReady = modelById(GEMMA3_MODEL_ID)?.let { model ->
            ModelArtifactIntegrity.matches(model.file, model.bytes, GEMMA3_MODEL_SHA256, modelDirectory)
        } == true
        val qwenReady = modelById(QWEN3_MODEL_ID)?.let { model ->
            ModelArtifactIntegrity.matches(model.file, model.bytes, RECOMMENDED_MODEL_SHA256, modelDirectory)
        } == true
        val requiredBytes =
            (if (gemmaReady) 0L else RECOMMENDED_GEMMA3_BYTES_ESTIMATE) +
            (if (qwenReady) 0L else RECOMMENDED_MODEL_BYTES_ESTIMATE) +
            512L * 1024L * 1024L
        require(modelDirectory.exists() || modelDirectory.mkdirs()) { "Cannot create MANA model directory." }
        require(modelDirectory.usableSpace >= requiredBytes) {
            "Недостаточно места для полного движка MANA и безопасной установки. Нужно примерно ${requiredBytes / (1024L * 1024L)} МБ свободного места."
        }
        if (!gemmaReady) {
            downloadRecommendedGemma3(true) { downloaded, total ->
                runCatching { onStage(RECOMMENDED_GEMMA3_NAME, downloaded, total) }
            }
        }
        if (!qwenReady) {
            downloadRecommendedQwen3(true) { downloaded, total ->
                runCatching { onStage(RECOMMENDED_MODEL_NAME, downloaded, total) }
            }
        }
        activateModel(GEMMA3_MODEL_ID)
        return installedModels()
    }

    private fun downloadPinnedModel(
        modelId: String,
        url: String,
        expectedSha256: String,
        licenseId: String,
        minimumBytes: Long,
        maximumBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): ActiveModel {
        val connection = (URL(url).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", "MANA-XZ/4.0")
        }
        try {
            connection.connect()
            require(connection.responseCode == HttpsURLConnection.HTTP_OK) {
                "Model host returned HTTP ${connection.responseCode}."
            }
            require(connection.url.protocol.equals("https", ignoreCase = true)) {
                "Model download was redirected away from HTTPS."
            }
            val expectedBytes = connection.contentLengthLong
            require(expectedBytes in minimumBytes..maximumBytes) {
                "Unexpected model file size: $expectedBytes bytes."
            }
            val artifact = ManaModelArtifact(
                id = modelId,
                fileName = "mana-${expectedSha256.take(16)}.gguf",
                expectedBytes = expectedBytes,
                expectedSha256 = expectedSha256,
                licenseId = licenseId,
                licenseAccepted = true,
                maxBytes = maximumBytes
            )
            onProgress(0L, expectedBytes)
            val monitored = object : FilterInputStream(connection.inputStream) {
                private var downloaded = 0L
                private var nextUpdate = 16L * 1024L * 1024L
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    val count = super.read(buffer, offset, length)
                    if (count > 0) {
                        downloaded += count
                        if (downloaded >= nextUpdate || downloaded == expectedBytes) {
                            runCatching { onProgress(downloaded, expectedBytes) }
                            nextUpdate = downloaded + 16L * 1024L * 1024L
                        }
                    }
                    return count
                }
            }
            manager.install(artifact, monitored)
            activateModel(modelId)
            return modelById(modelId)
                ?: error("Downloaded GGUF did not pass the active-model metadata check.")
        } finally {
            connection.disconnect()
        }
    }

    /** Switches between already installed, checksum-verified models without downloading again. */
    fun activateModel(modelId: String): ActiveModel {
        require(modelId.matches(MODEL_ID_PATTERN)) { "Invalid model ID." }
        val model = modelById(modelId) ?: error("Requested model is not installed.")
        require(ModelArtifactIntegrity.matches(model.file, model.bytes, model.sha256, modelDirectory)) {
            "Model SHA-256 verification failed; activation was refused."
        }
        val directory = modelDirectory.canonicalFile
        require(activePointer.canonicalFile.parentFile == directory)
        val temp = File.createTempFile("mana-active-", ".part", directory)
        try {
            temp.writeText(modelId, Charsets.UTF_8)
            try {
                Files.move(temp.toPath(), activePointer.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), activePointer.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
        return model
    }

    fun installedModels(): List<ActiveModel> =
        listOf(GEMMA3_MODEL_ID, QWEN3_MODEL_ID, CUSTOM_MODEL_ID, LEGACY_ACTIVE_MODEL_ID)
            .mapNotNull(::modelById)

    private fun modelById(modelId: String): ActiveModel? {
        val root = modelDirectory.canonicalFile
        val metadata = File(root, "$modelId.metadata")
        if (!metadata.isFile) return null
        val values = runCatching {
            metadata.readLines().mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null
                else line.substring(0, separator) to line.substring(separator + 1)
            }.toMap()
        }.getOrNull() ?: return null

        val fileName = values["file"] ?: return null
        if (!fileName.matches(MODEL_FILE_PATTERN)) return null
        val bytes = values["bytes"]?.toLongOrNull()?.takeIf { it > 0L && it <= MAX_MODEL_BYTES }
            ?: return null
        val sha256 = values["sha256"]?.takeIf { it.matches(SHA256_PATTERN) } ?: return null
        val licenseId = values["license"]?.takeIf { it.matches(LICENSE_ID_PATTERN) } ?: return null
        val file = File(root, fileName).canonicalFile
        if (file.parentFile != root || !file.isFile || file.length() != bytes) return null
        return ActiveModel(file, bytes, sha256.lowercase(), licenseId, modelId)
    }

    /**
     * Imports the offline MANA-XZ-FULL-ENGINE ZIP. GGUF entries are streamed directly
     * from the ZIP into the atomic model installer, so no second 2.1-GB staging copy
     * is created. Only the two pinned model paths are accepted.
     */
    fun importFullEngineBundle(
        uri: Uri,
        ownerAcceptedGemmaTerms: Boolean,
        ownerAcceptedQwenLicense: Boolean,
        onStage: (modelName: String, installedBytes: Long) -> Unit = { _, _ -> }
    ): List<ActiveModel> {
        require(ownerAcceptedGemmaTerms && ownerAcceptedQwenLicense) {
            "Both model licenses must be accepted before importing the full engine bundle."
        }
        val installed = linkedMapOf<String, ActiveModel>()
        var manifestSeen = false
        var manifestGemmaBytes = -1L
        var manifestQwenBytes = -1L
        var gemmaTermsSeen = false
        var apacheLicenseSeen = false
        val source = appContext.contentResolver.openInputStream(uri)
            ?: error("Android could not open the selected MANA engine bundle.")
        ZipInputStream(source).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.name.startsWith("/") && !entry.name.contains("../") && !entry.name.contains("\\\\")) {
                    "Unsafe path in MANA engine bundle."
                }
                when (entry.name) {
                    "models/gemma-3-1b-it-Q4_K_M.gguf" -> {
                        require(manifestSeen) { "MANA engine manifest must precede model files." }
                        require(GEMMA3_MODEL_ID !in installed) { "Duplicate Gemma 3 entry in engine bundle." }
                        val bytes = entry.size
                        require(bytes == manifestGemmaBytes && bytes in MIN_GEMMA3_MODEL_BYTES..MAX_GEMMA3_MODEL_BYTES) {
                            "Gemma 3 entry has an unexpected uncompressed size: $bytes"
                        }
                        val artifact = ManaModelArtifact(
                            id = GEMMA3_MODEL_ID,
                            fileName = "mana-${GEMMA3_MODEL_SHA256.take(16)}.gguf",
                            expectedBytes = bytes,
                            expectedSha256 = GEMMA3_MODEL_SHA256,
                            licenseId = GEMMA3_LICENSE_ID,
                            licenseAccepted = true,
                            maxBytes = MAX_GEMMA3_MODEL_BYTES
                        )
                        manager.install(artifact, nonClosingEntryStream(zip))
                        installed[GEMMA3_MODEL_ID] = modelById(GEMMA3_MODEL_ID)
                            ?: error("Gemma 3 model metadata did not pass validation.")
                        runCatching { onStage(RECOMMENDED_GEMMA3_NAME, bytes) }
                    }
                    "models/Qwen3-1.7B-Q4_K_M.gguf" -> {
                        require(manifestSeen) { "MANA engine manifest must precede model files." }
                        require(QWEN3_MODEL_ID !in installed) { "Duplicate Qwen3 entry in engine bundle." }
                        val bytes = entry.size
                        require(bytes == manifestQwenBytes && bytes in MIN_RECOMMENDED_MODEL_BYTES..MAX_RECOMMENDED_MODEL_BYTES) {
                            "Qwen3 entry has an unexpected uncompressed size: $bytes"
                        }
                        val artifact = ManaModelArtifact(
                            id = QWEN3_MODEL_ID,
                            fileName = "mana-${RECOMMENDED_MODEL_SHA256.take(16)}.gguf",
                            expectedBytes = bytes,
                            expectedSha256 = RECOMMENDED_MODEL_SHA256,
                            licenseId = "Apache-2.0",
                            licenseAccepted = true,
                            maxBytes = MAX_RECOMMENDED_MODEL_BYTES
                        )
                        manager.install(artifact, nonClosingEntryStream(zip))
                        installed[QWEN3_MODEL_ID] = modelById(QWEN3_MODEL_ID)
                            ?: error("Qwen3 model metadata did not pass validation.")
                        runCatching { onStage(RECOMMENDED_MODEL_NAME, bytes) }
                    }
                    "BUNDLE_MANIFEST.json" -> {
                        require(!manifestSeen && entry.size in 1..64_000) { "Invalid or duplicate engine bundle manifest." }
                        val manifestText = readSmallEntry(zip, 64_000)
                        val manifest = org.json.JSONObject(manifestText)
                        require(manifest.optString("bundle") == "MANA-XZ-FULL-ENGINE") { "Wrong MANA engine bundle type." }
                        require(manifest.optInt("schemaVersion") == 1) { "Unsupported MANA engine bundle schema." }
                        val models = manifest.getJSONObject("models")
                        val gemma = models.getJSONObject("gemma3")
                        val qwen = models.getJSONObject("qwen3")
                        require(gemma.getString("file") == "models/gemma-3-1b-it-Q4_K_M.gguf")
                        require(gemma.getString("sha256").equals(GEMMA3_MODEL_SHA256, ignoreCase = true))
                        require(gemma.getString("license") == GEMMA3_LICENSE_ID)
                        require(qwen.getString("file") == "models/Qwen3-1.7B-Q4_K_M.gguf")
                        require(qwen.getString("sha256").equals(RECOMMENDED_MODEL_SHA256, ignoreCase = true))
                        require(qwen.getString("license") == "Apache-2.0")
                        manifestGemmaBytes = gemma.getLong("bytes")
                        manifestQwenBytes = qwen.getLong("bytes")
                        require(manifestGemmaBytes in MIN_GEMMA3_MODEL_BYTES..MAX_GEMMA3_MODEL_BYTES)
                        require(manifestQwenBytes in MIN_RECOMMENDED_MODEL_BYTES..MAX_RECOMMENDED_MODEL_BYTES)
                        val requiredBytes = manifestGemmaBytes + manifestQwenBytes + 512L * 1024L * 1024L
                        require(modelDirectory.exists() || modelDirectory.mkdirs()) { "Cannot create MANA model directory." }
                        require(modelDirectory.usableSpace >= requiredBytes) {
                            "Недостаточно места для импорта полного движка. Требуется около ${requiredBytes / (1024L * 1024L)} МБ свободного места."
                        }
                        manifestSeen = true
                    }
                    "licenses/GEMMA_TERMS_OF_USE.md" -> {
                        require(entry.size in 1..256_000) { "Invalid Gemma terms file size." }
                        gemmaTermsSeen = readSmallEntry(zip, 256_000).contains("Gemma Terms of Use")
                    }
                    "licenses/APACHE-2.0.txt" -> {
                        require(entry.size in 1..64_000) { "Invalid Apache license file size." }
                        apacheLicenseSeen = readSmallEntry(zip, 64_000).contains("Apache License")
                    }
                    "licenses/GEMMA_NOTICE.txt", "README_INSTALL_RU.md", "SHA256SUMS.txt" ->
                        skipEntry(zip, entry.size, MAX_BUNDLE_METADATA_BYTES)
                    "app/MANA-XZ-debug.apk" -> skipEntry(zip, entry.size, MAX_BUNDLE_APK_BYTES)
                    else -> throw IllegalArgumentException("Unrecognized entry in MANA engine bundle: ${entry.name}")
                }
                zip.closeEntry()
            }
        }
        require(manifestSeen) { "MANA engine bundle manifest is missing or invalid." }
        require(gemmaTermsSeen && apacheLicenseSeen) { "Required model license documents are missing." }
        require(GEMMA3_MODEL_ID in installed && QWEN3_MODEL_ID in installed) {
            "The complete engine bundle must contain both Gemma 3 and Qwen3 model weights."
        }
        activateModel(GEMMA3_MODEL_ID)
        return installedModels()
    }

    private fun nonClosingEntryStream(zip: ZipInputStream): FilterInputStream =
        object : FilterInputStream(zip) {
            override fun close() = Unit
        }

    private fun readSmallEntry(zip: ZipInputStream, maximumBytes: Long): String {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var copied = 0L
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            copied += count
            require(copied <= maximumBytes) { "MANA engine bundle metadata entry exceeded its size limit." }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun skipEntry(zip: ZipInputStream, declaredBytes: Long, maximumBytes: Long) {
        require(declaredBytes in 0..maximumBytes) { "Unexpected metadata entry size in MANA engine bundle." }
        var copied = 0L
        val buffer = ByteArray(8192)
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            copied += count
            require(copied <= maximumBytes) { "MANA engine bundle metadata entry exceeded its size limit." }
        }
    }

    /** Metadata/length lookup suitable for UI and availability probes; no full re-hash. */
    fun activeModel(): ActiveModel? {
        val id = if (activePointer.isFile) {
            activePointer.readText(Charsets.UTF_8).trim().takeIf { it.matches(MODEL_ID_PATTERN) } ?: return null
        } else LEGACY_ACTIVE_MODEL_ID
        return modelById(id)
    }

    /** Recomputes the full digest immediately before a native model is loaded. */
    fun verifyActiveModel(): ActiveModel? {
        val model = activeModel() ?: return null
        return if (ModelArtifactIntegrity.matches(model.file, model.bytes, model.sha256, modelDirectory)) model else null
    }

    private fun queryDisplayName(uri: Uri): String {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index)?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "selected-model"
    }

    private fun digestSource(uri: Uri): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        (appContext.contentResolver.openInputStream(uri)
            ?: error("Android could not read the selected GGUF document.")).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                count += read
                require(count <= MAX_MODEL_BYTES) { "GGUF model exceeds the 16 GiB safety limit." }
                digest.update(buffer, 0, read)
            }
        }
        require(count > 0L) { "Selected GGUF file is empty." }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        return count to hash
    }

    companion object {
        const val MAX_MODEL_BYTES = 16L * 1024L * 1024L * 1024L
        const val RECOMMENDED_MODEL_NAME = "Qwen3 1.7B Q4_K_M"
        const val RECOMMENDED_MODEL_BYTES_ESTIMATE = 1_280_000_000L
        const val RECOMMENDED_GEMMA3_NAME = "Gemma 3 1B IT Q4_K_M"
        const val RECOMMENDED_GEMMA3_BYTES_ESTIMATE = 806_000_000L
        const val QWEN3_MODEL_ID = "mana-qwen3-1.7b-q4km"
        const val GEMMA3_MODEL_ID = "mana-gemma3-1b-q4km"
        private const val CUSTOM_MODEL_ID = "mana-custom-gguf"
        private const val LEGACY_ACTIVE_MODEL_ID = "mana-gguf-active"
        const val RECOMMENDED_MODEL_SHA256 =
            "72c5c3cb38fa32d5256e2fe30d03e7a64c6c79e668ad84057e3bd66e250b24fb"
        const val BUNDLED_QWEN3_ASSET = "mana/models/Qwen_Qwen3-1.7B-Q4_K_M.gguf"
        const val GEMMA3_MODEL_SHA256 =
            "8ccc5cd1f1b3602548715ae25a66ed73fd5dc68a210412eea643eb20eb75a135"
        const val GEMMA3_LICENSE_ID = "Gemma-Terms-2026-04-01"
        private const val RECOMMENDED_MODEL_URL =
            "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_K_M.gguf"
        private const val GEMMA3_MODEL_URL =
            "https://huggingface.co/ggml-org/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf"
        private const val MIN_RECOMMENDED_MODEL_BYTES = 1_000_000_000L
        private const val MAX_RECOMMENDED_MODEL_BYTES = 1_500_000_000L
        private const val MIN_GEMMA3_MODEL_BYTES = 750_000_000L
        private const val MAX_GEMMA3_MODEL_BYTES = 900_000_000L
        private const val MAX_BUNDLE_METADATA_BYTES = 512_000L
        private const val MAX_BUNDLE_APK_BYTES = 500L * 1024L * 1024L
        private val SHA256_PATTERN = Regex("[a-fA-F0-9]{64}")
        private val MODEL_FILE_PATTERN = Regex("mana-[a-f0-9]{16}\\.gguf")
        private val MODEL_ID_PATTERN = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{1,63}")
        private val LICENSE_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9 ._:/+()-]{0,159}")
    }
}
