package com.mana.os.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.io.path.createTempDirectory

class ManaLocalModelInventoryTest {
    @Test
    fun selectedModelComesFirstThenVerifiedCatalogAndSortedLocalFallbacks() {
        val root = createTempDirectory("mana-model-inventory").toFile()
        try {
            val selected = File(root, "preferred.gguf").apply { writeText("selected") }
            val second = File(root, "zeta.litertlm").apply { writeText("zeta") }
            val third = File(root, "alpha.gguf").apply { writeText("alpha") }
            val ignored = File(root, "readme.txt").apply { writeText("not a model") }
            val catalogDir = createTempDirectory("mana-catalog-model").toFile()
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
    fun selectedModelMarkerIsAtomicallyWrittenAndRejectsUnsafeNames() {
        val root = createTempDirectory("mana-model-marker-write").toFile()
        try {
            val marker = File(root, "selected-model.active")
            val inventory = ManaLocalModelInventory()

            inventory.writeSelectedFileName(marker, "gemma-4-E2B-it.litertlm")
            assertEquals("gemma-4-E2B-it.litertlm", inventory.readSelectedFileName(marker))

            try {
                inventory.writeSelectedFileName(marker, "../outside.gguf")
                throw AssertionError("Unsafe model marker name must be rejected.")
            } catch (_: IllegalArgumentException) {
                // Expected: the prior valid marker must remain intact.
            }

            assertEquals("gemma-4-E2B-it.litertlm", inventory.readSelectedFileName(marker))
            assertTrue(!File(root, "selected-model.active.tmp").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun selectedVerifiedCatalogModelCanBePreferredByFilename() {
        val root = createTempDirectory("mana-model-selected-catalog").toFile()
        val catalogDir = createTempDirectory("mana-model-selected-catalog-external").toFile()
        try {
            val previous = File(root, "previous.gguf").apply { writeText("previous") }
            val verified = File(catalogDir, "gemma-4-E2B-it.litertlm").apply { writeText("verified") }

            val result = ManaLocalModelInventory().candidates(
                modelDirectory = root,
                selectedFileName = verified.name,
                verifiedCatalogModel = verified
            )

            assertEquals(
                listOf(verified.canonicalFile, previous.canonicalFile),
                result
            )
        } finally {
            root.deleteRecursively()
            catalogDir.deleteRecursively()
        }
    }

    @Test
    fun selectedModelMarkerIsBoundedAndAcceptsOnlyPlainFileNames() {
        val root = createTempDirectory("mana-model-marker").toFile()
        try {
            val valid = File(root, "selected-model.active")
            valid.writeText("local-model.gguf")
            assertEquals("local-model.gguf", ManaLocalModelInventory().readSelectedFileName(valid))

            valid.writeText("../outside.gguf")
            assertEquals(null, ManaLocalModelInventory().readSelectedFileName(valid))

            valid.writeText("x".repeat(129))
            assertEquals(null, ManaLocalModelInventory().readSelectedFileName(valid))

            valid.writeBytes(byteArrayOf(0xFF.toByte()))
            assertEquals(null, ManaLocalModelInventory().readSelectedFileName(valid))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsTraversalEmptyFilesAndUnverifiedExternalModels() {
        val root = createTempDirectory("mana-model-inventory").toFile()
        val outside = createTempDirectory("mana-outside-model").toFile()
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

    @Test
    fun boundsFallbackInventoryAndKeepsDeterministicOrder() {
        val root = createTempDirectory("mana-model-inventory-bound").toFile()
        try {
            repeat(40) { index ->
                File(root, "model-%02d.gguf".format(index)).writeText("model-$index")
            }

            val result = ManaLocalModelInventory().candidates(root, null, null)

            assertEquals(16, result.size)
            assertEquals((0 until 16).map { "model-%02d.gguf".format(it) }, result.map { it.name })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun invalidSymlinksDoNotConsumeFallbackInventoryLimit() {
        val root = createTempDirectory("mana-model-symlink-limit").toFile()
        val outside = createTempDirectory("mana-model-symlink-outside").toFile()
        try {
            repeat(20) { index ->
                val target = File(outside, "external-%02d.gguf".format(index)).apply { writeText("external") }
                java.nio.file.Files.createSymbolicLink(
                    File(root, "a-link-%02d.gguf".format(index)).toPath(),
                    target.toPath()
                )
            }
            val valid = File(root, "z-valid.gguf").apply { writeText("valid local model") }

            val result = ManaLocalModelInventory().candidates(root, null, null)

            assertEquals(listOf(valid.canonicalFile), result)
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun caseCollidingModelNamesHaveStableTieBreakOrder() {
        val root = createTempDirectory("mana-model-case-order").toFile()
        try {
            File(root, "alpha.gguf").writeText("lower")
            File(root, "Alpha.gguf").writeText("upper")

            val result = ManaLocalModelInventory().candidates(root, null, null)

            assertEquals(listOf("Alpha.gguf", "alpha.gguf"), result.map { it.name })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsSymlinkedModelThatResolvesOutsidePrivateDirectory() {
        val root = createTempDirectory("mana-model-root").toFile()
        val outside = createTempDirectory("mana-model-outside").toFile()
        try {
            val local = File(root, "local.gguf").apply { writeText("local model") }
            val external = File(outside, "external.gguf").apply { writeText("external model") }
            val link = File(root, "linked.gguf")
            java.nio.file.Files.createSymbolicLink(link.toPath(), external.toPath())

            val result = ManaLocalModelInventory().candidates(root, null, null)

            assertEquals(listOf(local.canonicalFile), result)
            assertTrue(link !in result)
            assertTrue(external !in result)
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

}
