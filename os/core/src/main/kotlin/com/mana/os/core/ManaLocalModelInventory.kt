package com.mana.os.core

import java.io.File

/**
 * Deterministic inventory for offline model discovery.
 *
 * Only direct children of the app-private model directory are treated as imported
 * models. A publisher-verified catalog artifact may live in its own app-private
 * download directory and is admitted separately.
 */
class ManaLocalModelInventory {
    fun candidates(
        modelDirectory: File,
        selectedFileName: String?,
        verifiedCatalogModel: File?
    ): List<File> {
        val root = modelDirectory.canonicalFile
        val result = linkedMapOf<String, File>()

        fun add(file: File?, allowOutsideRoot: Boolean = false) {
            if (file == null || !file.isFile || !file.canRead() || file.length() <= 0L) return
            val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return
            if (canonical.extension.lowercase() !in SUPPORTED_EXTENSIONS) return
            if (!allowOutsideRoot && canonical.parentFile != root) return
            result.putIfAbsent(canonical.path, canonical)
        }

        val selectedName = selectedFileName
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,128}")) }
        val verifiedCatalogFile = verifiedCatalogModel?.canonicalFile

        // A newly completed publisher-verified download can be selected by its exact
        // filename even though DownloadManager stores it outside the private model folder.
        if (selectedName != null && verifiedCatalogFile?.name == selectedName) {
            add(verifiedCatalogFile, allowOutsideRoot = true)
        } else {
            selectedName?.let { add(File(root, it)) }
        }

        add(verifiedCatalogModel, allowOutsideRoot = true)

        root.listFiles()
            ?.asSequence()
            ?.filter { candidate ->
                candidate.isFile && candidate.canRead() && candidate.length() > 0L &&
                    candidate.extension.lowercase() in SUPPORTED_EXTENSIONS &&
                    runCatching { candidate.canonicalFile.parentFile == root }.getOrDefault(false)
            }
            ?.sortedWith(compareBy<File> { it.name.lowercase() }.thenBy { it.name })
            ?.take(MAX_FALLBACK_MODELS)
            ?.forEach { add(it) }

        // Bound startup retries even when the owner has imported a very large model folder.
        return result.values.take(MAX_CANDIDATES).toList()
    }

    /**
     * Atomically persist a plain model filename. A process interruption cannot expose
     * a partially written selection marker to the next Engine startup.
     */
    fun writeSelectedFileName(markerFile: File, fileName: String) {
        require(fileName.matches(Regex("[A-Za-z0-9._-]{1,128}"))) {
            "Selected model marker must contain a plain filename"
        }
        val parent = markerFile.absoluteFile.parentFile
            ?: throw IllegalArgumentException("Selected model marker must have a parent directory.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Could not create selected model marker directory.")
        }
        val temporary = File(parent, markerFile.name + ".tmp")
        try {
            java.io.FileOutputStream(temporary).use { output ->
                output.write(fileName.toByteArray(Charsets.US_ASCII))
                output.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temporary.toPath(),
                    markerFile.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temporary.toPath(),
                    markerFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            runCatching { temporary.delete() }
        }
    }

    /** Read a selected-model marker with a strict 128-byte bound and filename-only syntax. */
    fun readSelectedFileName(markerFile: File): String? {
        if (!markerFile.isFile || !markerFile.canRead()) return null
        val bytes = ByteArray(MAX_MARKER_BYTES + 1)
        var total = 0
        markerFile.inputStream().use { input ->
            while (total < bytes.size) {
                val count = input.read(bytes, total, bytes.size - total)
                if (count < 0) break
                total += count
            }
        }
        if (total !in 1..MAX_MARKER_BYTES) return null
        val name = String(bytes, 0, total, Charsets.US_ASCII)
        return name.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,128}")) }
    }

    companion object {
        private const val MAX_MARKER_BYTES = 128
        private const val MAX_FALLBACK_MODELS = 16
        private const val MAX_CANDIDATES = 18
        private val SUPPORTED_EXTENSIONS = setOf("gguf", "litertlm")
    }
}
