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

        selectedFileName
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,128}")) }
            ?.let { add(File(root, it)) }

        add(verifiedCatalogModel, allowOutsideRoot = true)

        root.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension.lowercase() in SUPPORTED_EXTENSIONS }
            ?.sortedBy { it.name.lowercase() }
            ?.forEach { add(it) }

        return result.values.toList()
    }

    companion object {
        private val SUPPORTED_EXTENSIONS = setOf("gguf", "litertlm")
    }
}
