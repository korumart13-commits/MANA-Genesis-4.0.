package com.mana.launcher

import android.content.Context
import android.net.Uri
import com.mana.os.core.ManaModelArtifact
import com.mana.os.core.ManaModelManagerService
import java.io.File
import java.io.FilterInputStream
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

/**
 * Verified private installer for the primary MANA Gemma 4 E2B LiteRT-LM model.
 * The APK contains the runtime; the full bundle carries the 2.59-GB weights.
 */
class ManaLitertLmModelStore(context: Context) {
    private val app = context.applicationContext
    private val modelDirectory = File(app.filesDir, "mana/models")
    private val manager = ManaModelManagerService(modelDirectory)

    data class InstalledModel(
        val file: File,
        val bytes: Long,
        val sha256: String,
        val licenseId: String
    )

    fun downloadRecommendedGemma4(
        ownerAcceptedApacheLicense: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): InstalledModel {
        require(ownerAcceptedApacheLicense) { "Owner acceptance of Apache-2.0 is required." }
        verifyInstalledModel()?.let { return it }

        val connection = (URL(MODEL_URL).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 180_000
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", "MANA-XZ/4.0")
        }
        try {
            connection.connect()
            require(connection.responseCode == HttpsURLConnection.HTTP_OK) {
                "Gemma 4 host returned HTTP ${connection.responseCode}."
            }
            require(connection.url.protocol.equals("https", ignoreCase = true)) {
                "Gemma 4 download redirected away from HTTPS."
            }
            val total = connection.contentLengthLong
            require(total == MODEL_BYTES) {
                "Unexpected Gemma 4 model size: $total bytes; expected $MODEL_BYTES."
            }
            preflightStorage(total)
            onProgress(0L, total)
            val monitored = object : FilterInputStream(connection.inputStream) {
                private var downloaded = 0L
                private var nextUpdate = 16L * 1024L * 1024L
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    val count = super.read(buffer, offset, length)
                    if (count > 0) {
                        downloaded += count
                        if (downloaded >= nextUpdate || downloaded == total) {
                            runCatching { onProgress(downloaded, total) }
                            nextUpdate = downloaded + 16L * 1024L * 1024L
                        }
                    }
                    return count
                }
            }
            val result = manager.install(modelArtifact(total), monitored)
            return InstalledModel(result.modelFile, result.bytesWritten, result.sha256, result.licenseId)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Imports the model straight from the supplied full-engine ZIP into private storage.
     * The archive must be ZIP_STORED with manifest first so sizes can be preflighted.
     */
    fun importFullEngineBundle(
        uri: Uri,
        ownerAcceptedApacheLicense: Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): InstalledModel {
        require(ownerAcceptedApacheLicense) { "Owner acceptance of Apache-2.0 is required." }
        val source = app.contentResolver.openInputStream(uri)
            ?: error("Android could not open the MANA full-engine archive.")
        var manifestSeen = false
        var modelSeen = false
        var apkSeen = false
        var licenseSeen = false
        var manifestModelBytes = -1L
        var manifestApkBytes = -1L
        var manifestApkSha256: String? = null
        var completedModel: InstalledModel? = null

        ZipInputStream(source).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.name.startsWith("/") && !entry.name.contains("../") && !entry.name.contains(92.toChar())) {
                    "Unsafe path in MANA full-engine archive."
                }
                when (entry.name) {
                    "BUNDLE_MANIFEST.json" -> {
                        require(!manifestSeen && (entry.size == -1L || entry.size in 1..64_000)) {
                            "Missing, duplicate or oversized full-engine manifest."
                        }
                        val manifest = org.json.JSONObject(readSmallEntry(zip, 64_000))
                        require(manifest.optString("bundle") == BUNDLE_ID)
                        require(manifest.optInt("schemaVersion") == BUNDLE_SCHEMA)
                        val model = manifest.getJSONObject("model")
                        require(model.getString("file") == MODEL_ENTRY)
                        require(model.getString("sha256").equals(MODEL_SHA256, ignoreCase = true))
                        require(model.getString("license") == "Apache-2.0")
                        manifestModelBytes = model.getLong("bytes")
                        require(manifestModelBytes == MODEL_BYTES)
                        val appManifest = manifest.getJSONObject("app")
                        require(appManifest.getString("file") == "app/MANA-XZ-debug.apk")
                        require(appManifest.getString("package") == "com.mana.launcher")
                        manifestApkBytes = appManifest.getLong("bytes")
                        manifestApkSha256 = appManifest.getString("sha256")
                        require(manifestApkBytes in 1..MAX_APK_BYTES)
                        require(checkNotNull(manifestApkSha256).matches(SHA256_PATTERN))
                        preflightStorage(manifestModelBytes)
                        manifestSeen = true
                    }
                    MODEL_ENTRY -> {
                        require(manifestSeen && !modelSeen) { "Gemma 4 model must occur once after the manifest." }
                        require(entry.size == -1L || entry.size == manifestModelBytes) {
                            "Gemma 4 model entry length differs from the signed bundle manifest."
                        }
                        onProgress(0L, manifestModelBytes)
                        val monitored = object : FilterInputStream(zip) {
                            private var copied = 0L
                            private var nextUpdate = 16L * 1024L * 1024L
                            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                                val count = super.read(buffer, offset, length)
                                if (count > 0) {
                                    copied += count
                                    if (copied >= nextUpdate || copied == manifestModelBytes) {
                                        runCatching { onProgress(copied, manifestModelBytes) }
                                        nextUpdate = copied + 16L * 1024L * 1024L
                                    }
                                }
                                return count
                            }
                            override fun close() = Unit
                        }
                        val result = manager.install(modelArtifact(manifestModelBytes), monitored)
                        completedModel = InstalledModel(
                            result.modelFile,
                            result.bytesWritten,
                            result.sha256,
                            result.licenseId
                        )
                        modelSeen = true
                    }
                    "app/MANA-XZ-debug.apk" -> {
                        require(manifestSeen && !apkSeen && (entry.size == -1L || entry.size == manifestApkBytes))
                        verifyEntryDigest(zip, manifestApkBytes, checkNotNull(manifestApkSha256), MAX_APK_BYTES)
                        apkSeen = true
                    }
                    "licenses/APACHE-2.0.txt" -> {
                        require(entry.size == -1L || entry.size in 1..64_000)
                        licenseSeen = readSmallEntry(zip, 64_000).contains("Apache License")
                    }
                    "README_INSTALL_RU.md", "SHA256SUMS.txt" ->
                        skipEntry(zip, MAX_METADATA_BYTES)
                    else -> throw IllegalArgumentException("Unrecognized MANA engine archive entry: ${entry.name}")
                }
                zip.closeEntry()
            }
        }
        require(manifestSeen && modelSeen && apkSeen && licenseSeen) {
            "The archive is incomplete: APK, Gemma 4 model, manifest or Apache-2.0 license is missing."
        }
        return installedModel() ?: completedModel
            ?: error("Gemma 4 model metadata did not pass its final integrity check.")
    }

    fun installedModel(): InstalledModel? {
        val metadata = File(modelDirectory, "$MODEL_ID.metadata")
        if (!metadata.isFile) return null
        val values = runCatching {
            metadata.readLines().mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1)
            }.toMap()
        }.getOrNull() ?: return null
        val name = values["file"] ?: return null
        if (name != MODEL_FILE) return null
        val bytes = values["bytes"]?.toLongOrNull()?.takeIf { it == MODEL_BYTES } ?: return null
        val sha = values["sha256"]?.takeIf { it.equals(MODEL_SHA256, ignoreCase = true) } ?: return null
        if (values["license"] != "Apache-2.0") return null
        val root = modelDirectory.canonicalFile
        val file = File(root, name).canonicalFile
        if (file.parentFile != root || !file.isFile || file.length() != bytes) return null
        return InstalledModel(file, bytes, sha.lowercase(), "Apache-2.0")
    }

    fun verifyInstalledModel(): InstalledModel? {
        val model = installedModel() ?: return null
        return if (ModelArtifactIntegrity.matches(model.file, model.bytes, MODEL_SHA256, modelDirectory)) {
            model
        } else null
    }

    private fun modelArtifact(bytes: Long) = ManaModelArtifact(
        id = MODEL_ID,
        fileName = MODEL_FILE,
        expectedBytes = bytes,
        expectedSha256 = MODEL_SHA256,
        licenseId = "Apache-2.0",
        licenseAccepted = true,
        maxBytes = MODEL_MAX_BYTES
    )

    private fun preflightStorage(bytes: Long) {
        require(modelDirectory.exists() || modelDirectory.mkdirs()) { "Cannot create MANA model directory." }
        require(modelDirectory.isDirectory)
        val required = bytes + STORAGE_RESERVE_BYTES
        require(modelDirectory.usableSpace >= required) {
            "Недостаточно места для Gemma 4. Нужно не менее ${required / (1024L * 1024L)} МБ свободного пространства."
        }
    }

    private fun readSmallEntry(zip: ZipInputStream, limit: Long): String {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var copied = 0L
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            copied += count
            require(copied <= limit) { "Full-engine metadata entry exceeds its safety limit." }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun verifyEntryDigest(
        zip: ZipInputStream,
        expectedBytes: Long,
        expectedSha256: String,
        maximumBytes: Long
    ) {
        require(expectedBytes in 1..maximumBytes)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1024 * 1024)
        var copied = 0L
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            copied += count
            require(copied <= maximumBytes && copied <= expectedBytes) {
                "APK entry exceeded the declared full-engine bundle size."
            }
            digest.update(buffer, 0, count)
        }
        require(copied == expectedBytes) { "APK entry length does not match the bundle manifest." }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        require(actual.equals(expectedSha256, ignoreCase = true)) {
            "APK SHA-256 verification failed inside MANA full-engine bundle."
        }
    }

    private fun skipEntry(zip: ZipInputStream, limit: Long) {
        var copied = 0L
        val buffer = ByteArray(8192)
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            copied += count
            require(copied <= limit) { "Full-engine archive metadata entry exceeds its safety limit." }
        }
    }

    companion object {
        const val MODEL_NAME = "Gemma 4 E2B IT"
        const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
        const val MODEL_BYTES = 2_588_147_712L
        const val MODEL_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
        const val MODEL_ID = "mana-gemma4-e2b-it"
        const val MODEL_URL =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
        const val MODEL_ENTRY = "models/Gemma/gemma-4-E2B-it.litertlm"
        const val BUNDLE_ID = "MANA-XZ-FULL-ENGINE"
        const val BUNDLE_SCHEMA = 2
        private const val MODEL_MAX_BYTES = 2_700_000_000L
        private const val STORAGE_RESERVE_BYTES = 512L * 1024L * 1024L
        private const val MAX_APK_BYTES = 500L * 1024L * 1024L
        private const val MAX_METADATA_BYTES = 512_000L
        private val SHA256_PATTERN = Regex("[a-fA-F0-9]{64}")
    }
}
