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

/**
 * Owner-confirmed import store for one active local GGUF model.
 *
 * The source is read twice: first to compute the expected byte count and SHA-256,
 * then through ManaModelManagerService which verifies both values before atomically
 * replacing the active metadata. No network download or automatic model selection.
 */
class ManaGgufModelStore(context: Context) {
    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "mana/models")
    private val manager = ManaModelManagerService(modelDirectory)

    data class ActiveModel(
        val file: File,
        val bytes: Long,
        val sha256: String,
        val licenseId: String
    )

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
            id = ACTIVE_MODEL_ID,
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

        return verifyActiveModel()
            ?: error("GGUF file was copied but the active model metadata failed verification.")
    }

    /**
     * Downloads the pinned, Apache-2.0 Qwen3 1.7B Q4_K_M starter model only after
     * an explicit owner confirmation. The existing model manager verifies exact
     * Content-Length and SHA-256 before atomically activating the file.
     */
    fun downloadRecommendedQwen3(
        ownerAcceptedLicense: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): ActiveModel {
        require(ownerAcceptedLicense) { "Owner confirmation is required before downloading model weights." }
        val connection = (URL(RECOMMENDED_MODEL_URL).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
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
            require(expectedBytes in MIN_RECOMMENDED_MODEL_BYTES..MAX_RECOMMENDED_MODEL_BYTES) {
                "Unexpected model file size: $expectedBytes bytes."
            }
            val artifact = ManaModelArtifact(
                id = ACTIVE_MODEL_ID,
                fileName = "mana-${RECOMMENDED_MODEL_SHA256.take(16)}.gguf",
                expectedBytes = expectedBytes,
                expectedSha256 = RECOMMENDED_MODEL_SHA256,
                licenseId = "Apache-2.0",
                licenseAccepted = true,
                maxBytes = MAX_RECOMMENDED_MODEL_BYTES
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
            return verifyActiveModel()
                ?: error("Downloaded GGUF did not pass the active-model integrity check.")
        } finally {
            connection.disconnect()
        }
    }

    /** Metadata/length lookup suitable for UI and availability probes; no full re-hash. */
    fun activeModel(): ActiveModel? {
        val root = modelDirectory.canonicalFile
        val metadata = File(root, "$ACTIVE_MODEL_ID.metadata")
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
        return ActiveModel(file, bytes, sha256.lowercase(), licenseId)
    }

    /** Recomputes the full digest immediately before a native model is loaded. */
    fun verifyActiveModel(): ActiveModel? {
        val model = activeModel() ?: return null
        return if (ModelArtifactIntegrity.matches(
            model.file,
            model.bytes,
            model.sha256,
            modelDirectory
        )) model else null
    }

    private fun queryDisplayName(uri: Uri): String {
        appContext.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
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
        private const val ACTIVE_MODEL_ID = "mana-gguf-active"
        const val RECOMMENDED_MODEL_NAME = "Qwen3 1.7B Q4_K_M"
        const val RECOMMENDED_MODEL_BYTES_ESTIMATE = 1_280_000_000L
        private const val RECOMMENDED_MODEL_URL =
            "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_K_M.gguf"
        internal const val RECOMMENDED_MODEL_SHA256 =
            "72c5c3cb38fa32d5256e2fe30d03e7a64c6c79e668ad84057e3bd66e250b24fb"
        private const val MIN_RECOMMENDED_MODEL_BYTES = 1_000_000_000L
        private const val MAX_RECOMMENDED_MODEL_BYTES = 1_500_000_000L
        private val SHA256_PATTERN = Regex("[a-fA-F0-9]{64}")
        private val MODEL_FILE_PATTERN = Regex("mana-[a-f0-9]{16}\\.gguf")
        private val LICENSE_ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9 ._:/+()\\-]{0,159}")
    }
}
