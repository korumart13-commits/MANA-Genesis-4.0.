package com.mana.os.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ManaLocalModelInventoryTest {
    @Test
    fun selectedModelComesFirstThenVerifiedCatalogAndSortedLocalFallbacks() {
        val root = createTempDir(prefix = "mana-model-inventory")
        try {
            val selected = File(root, "preferred.gguf").apply { writeText("selected") }
            val second = File(root, "zeta.litertlm").apply { writeText("zeta") }
            val third = File(root, "alpha.gguf").apply { writeText("alpha") }
            val ignored = File(root, "readme.txt").apply { writeText("not a model") }
            val catalogDir = createTempDir(prefix = "mana-catalog-model")
            try {
                val catalog = File(catalogDir, "publisher-verified.litertlm").apply { writeText("verified") }
                val result = ManaLocalModelInventory().candidates(
                    root,
                    selected.name,
                    catalog
                )

                assertEquals(
                    listOf(selected.canonicalFile, catalog.canonicalFile, third.canonicalFile, second.canonicalFile),
                    result
                )
                assertTrue(ignored !in result)
            } finally {
                catalogDir.deleteRecursively()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsTraversalEmptyFilesAndUnverifiedExternalModels() {
        val root = createTempDir(prefix = "mana-model-inventory")
        val outside = createTempDir(prefix = "mana-outside-model")
        try {
            val local = File(root, "local.gguf").apply { writeText("valid") }
            val empty = File(root, "empty.gguf").apply { createNewFile() }
            val external = File(outside, "unverified.gguf").apply { writeText("not trusted") }

            val result = ManaLocalModelInventory().candidates(
                root,
                "../${external.name}",
                null
            )

            assertEquals(listOf(local.canonicalFile), result)
            assertTrue(empty !in result)
            assertTrue(external !in result)
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }
}
