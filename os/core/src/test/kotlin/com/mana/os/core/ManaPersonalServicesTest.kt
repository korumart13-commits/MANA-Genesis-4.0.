package com.mana.os.core

import java.io.File
import java.time.Duration
import java.time.Instant
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManaPersonalServicesTest {
    private fun diaryKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun diaryIsEncryptedAndSurvivesReload() {
        val directory = java.nio.file.Files.createTempDirectory("mana-diary").toFile()
        val file = File(directory, "diary.bin")
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val service = ManaDiaryService(EncryptedFileManaDiaryStore(file, provider))
        val entry = service.create("Private", "secret diary text", setOf("personal"))
        assertFalse(String(file.readBytes(), Charsets.UTF_8).contains("secret diary text"))
        val reloaded = ManaDiaryService(EncryptedFileManaDiaryStore(file, provider))
        assertEquals("secret diary text", reloaded.search("secret").single().body)
        assertEquals(setOf("personal"), reloaded.search("Private").single().tags)
        assertEquals(entry.id, reloaded.search("Private").single().id)
        directory.deleteRecursively()
    }

    @Test fun diaryRejectsReservedInternalDomainTags() {
        val directory = java.nio.file.Files.createTempDirectory("mana-diary-domain-tags").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "shared.bin")
        val diaryStore = EncryptedFileManaDiaryStore(file, provider, "mana.diary.domain-tags.test")
        val diary = ManaDiaryService(diaryStore)
        val memory = ManaMemoryService(EncryptedFileManaMemoryStore(diaryStore))
        val memoryItem = memory.remember("private", "memory-only content")

        assertFailsWith<IllegalArgumentException> {
            diary.create("Spoof", "must not enter memory", setOf("mana:memory"))
        }
        val diaryEntry = diary.create("Normal", "ordinary diary content", setOf("personal"))
        assertFailsWith<IllegalArgumentException> {
            diary.update(diaryEntry.id, "Spoof", "must not enter memory", setOf("mana:memory"))
        }
        assertEquals(listOf(memoryItem.id), memory.recall().map { it.id })
        assertEquals(listOf(diaryEntry.id), diary.search("").map { it.id })
        directory.deleteRecursively()
    }

    @Test fun encryptedDiaryRecoversLastAuthenticatedSnapshotAfterCorruption() {
        val directory = java.nio.file.Files.createTempDirectory("mana-diary-recovery").toFile()
        val file = File(directory, "diary.bin")
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val store = EncryptedFileManaDiaryStore(file, provider, "mana.diary.recovery.test")
        val first = ManaDiaryService(store)
        val preserved = first.create("Checkpoint one", "Known-good entry")
        first.create("Checkpoint two", "Newer entry")
        val damaged = file.readBytes()
        damaged[damaged.lastIndex] = (damaged.last().toInt() xor 0x01).toByte()
        file.writeBytes(damaged)

        val recovered = ManaDiaryService(
            EncryptedFileManaDiaryStore(file, provider, "mana.diary.recovery.test")
        )
        assertEquals(preserved.id, recovered.search("Known-good").single().id)
        assertTrue(recovered.search("Newer entry").isEmpty())
        assertTrue(File(directory, "diary.bin.previous").isFile)
        directory.deleteRecursively()
    }

    @Test fun diaryDeletionRequiresExplicitOwnerApproval() {
        val file = File(java.nio.file.Files.createTempDirectory("mana-diary-delete").toFile(), "diary.bin")
        val key = diaryKey()
        val service = ManaDiaryService(EncryptedFileManaDiaryStore(file, ManaSecretKeyProvider { key }))
        val entry = service.create("Entry", "Body")
        assertFailsWith<IllegalArgumentException> { service.delete(entry.id, approvedByUser = false) }
        service.delete(entry.id, approvedByUser = true)
        assertTrue(service.search("").isEmpty())
        file.parentFile?.deleteRecursively()
    }

    @Test fun lifeManagerRequiresApprovalForConsequentialTasks() {
        val life = ManaLifeManagerService()
        val task = life.add("Send an important message", requiresConfirmation = true)
        assertFailsWith<IllegalArgumentException> { life.complete(task.id, approvedByUser = false) }
        assertTrue(life.complete(task.id, approvedByUser = true).completed)
    }



    @Test fun lifeManagerPersistsDueDatesAcrossReload() {
        val directory = java.nio.file.Files.createTempDirectory("mana-life-due-date").toFile()
        val file = File(directory, "life.bin")
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val due = Instant.parse("2026-12-15T18:30:00Z")
        val first = ManaLifeManagerService(
            EncryptedFileManaLifeTaskStore(EncryptedFileManaDiaryStore(file, provider, "mana.life.due-date.test"))
        )
        val task = first.add("Prepare MANA release", dueAt = due)
        val reloaded = ManaLifeManagerService(
            EncryptedFileManaLifeTaskStore(EncryptedFileManaDiaryStore(file, provider, "mana.life.due-date.test"))
        )
        assertEquals(due, reloaded.list().single().dueAt)
        assertEquals(task.id, reloaded.list().single().id)
        directory.deleteRecursively()
    }

    @Test fun expiredMemoryIsExcludedFromRecallButRemainsAReviewCandidate() {
        val directory = java.nio.file.Files.createTempDirectory("mana-memory-expiry").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "memory.bin")
        val now = Instant.parse("2026-11-25T12:00:00Z")
        val service = ManaMemoryService(
            EncryptedFileManaMemoryStore(EncryptedFileManaDiaryStore(file, provider, "mana.memory.expiry"))
        )
        val expired = service.remember(
            "temporary",
            "expired note",
            expiresAt = now.minusSeconds(1),
            now = now.minusSeconds(60)
        )
        assertTrue(service.recall("expired", now).isEmpty())
        assertEquals(expired.id, service.expiredCandidates(now).single().id)
        directory.deleteRecursively()
    }

    @Test fun memoryUpdatesPreserveDiaryEntriesInSharedEncryptedStore() {
        val directory = java.nio.file.Files.createTempDirectory("mana-shared-memory-diary").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "shared.bin")
        val backing = EncryptedFileManaDiaryStore(file, provider, "mana.shared.test")
        val diary = ManaDiaryService(backing)
        val diaryEntry = diary.create("Important diary note", "Keep this entry across memory writes")
        val memory = ManaMemoryService(EncryptedFileManaMemoryStore(backing))

        val remembered = memory.remember("preference", "offline-first")
        memory.remember("project", "MANA Engine")
        memory.forget(remembered.id, approvedByUser = true)

        val reloadedDiary = ManaDiaryService(
            EncryptedFileManaDiaryStore(file, provider, "mana.shared.test")
        )
        val reloadedMemory = ManaMemoryService(
            EncryptedFileManaMemoryStore(
                EncryptedFileManaDiaryStore(file, provider, "mana.shared.test")
            )
        )
        assertEquals(diaryEntry.id, reloadedDiary.search("Important diary note").single().id)
        assertEquals("MANA Engine", reloadedMemory.recall("project").single().content)
        directory.deleteRecursively()
    }

    @Test fun independentMemoryServicesMergeMutationsWithoutStaleCacheLoss() {
        val directory = java.nio.file.Files.createTempDirectory("mana-memory-services").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "shared.bin")
        fun service() = ManaMemoryService(
            EncryptedFileManaMemoryStore(
                EncryptedFileManaDiaryStore(file, provider, "mana.memory.services.test")
            )
        )
        val first = service()
        val second = service()

        val firstItem = first.remember("first", "Written by first service")
        val secondItem = second.remember("second", "Written by second service")

        assertEquals(setOf(firstItem.id, secondItem.id), first.recall().map { it.id }.toSet())
        second.forget(firstItem.id, approvedByUser = true)
        assertEquals(listOf(secondItem.id), first.recall().map { it.id })

        directory.deleteRecursively()
    }

    @Test fun memoryIsEncryptedPersistentAndOwnerControlled() {
        val directory = java.nio.file.Files.createTempDirectory("mana-memory").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "memory.bin")
        val service = ManaMemoryService(
            EncryptedFileManaMemoryStore(EncryptedFileManaDiaryStore(file, provider, "mana.memory.test"))
        )
        val item = service.remember("preference", "prefers offline local-first MANA", pinned = true)
        assertFalse(String(file.readBytes(), Charsets.UTF_8).contains("offline local-first"))
        assertFailsWith<IllegalArgumentException> { service.forget(item.id, approvedByUser = false) }
        val reloaded = ManaMemoryService(
            EncryptedFileManaMemoryStore(EncryptedFileManaDiaryStore(file, provider, "mana.memory.test"))
        )
        assertEquals(item.id, reloaded.recall("offline").single().id)
        assertTrue(reloaded.expiredCandidates().isEmpty())
        reloaded.forget(item.id, approvedByUser = true)
        assertTrue(reloaded.recall().isEmpty())
        directory.deleteRecursively()
    }

    @Test fun lifeManagerCanPersistTasksInEncryptedLocalStore() {
        val directory = java.nio.file.Files.createTempDirectory("mana-life").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val store = EncryptedFileManaLifeTaskStore(
            EncryptedFileManaDiaryStore(File(directory, "life.bin"), provider)
        )
        val manager = ManaLifeManagerService(store)
        val task = manager.add("Review MANA update", Instant.parse("2026-12-01T10:00:00Z"), requiresConfirmation = true)
        manager.complete(task.id, approvedByUser = true)
        val reloaded = ManaLifeManagerService(
            EncryptedFileManaLifeTaskStore(EncryptedFileManaDiaryStore(File(directory, "life.bin"), provider))
        )
        assertTrue(reloaded.list(includeCompleted = true).single().completed)
        assertEquals(task.title, reloaded.list(includeCompleted = true).single().title)
        directory.deleteRecursively()
    }

    @Test fun receptionistPreservesRequestedDefaultsAndConsentGate() {
        val decision = ManaSmartReceptionistPolicy().onIncomingCall(numberKnown = false)
        assertEquals(Duration.ofSeconds(10), decision.delay)
        assertTrue(decision.unknownCaller)
        assertTrue(decision.offerSummary)
        assertTrue(decision.requiresOwnerConsent)
    }

    @Test fun gameActionsNeedSupportedAdapterAndOwnerApproval() {
        val adapter = object : ManaGameAdapter {
            override val id = "test-adapter"
            override fun supports(gameId: String, action: ManaGameAction) =
                gameId == "test-game" && action in setOf(ManaGameAction.READ_STATE, ManaGameAction.MOVE)
            override fun execute(gameId: String, action: ManaGameAction, payload: String) = "ok:$action"
        }
        val game = ManaGameIntelligenceService(listOf(adapter))
        game.beginSession("test-game", "test-adapter")
        assertEquals("ok:READ_STATE", game.perform("test-game", ManaGameAction.READ_STATE))
        assertFailsWith<IllegalArgumentException> {
            game.perform("test-game", ManaGameAction.MOVE, ownerApproved = false)
        }
        assertEquals("ok:MOVE", game.perform("test-game", ManaGameAction.MOVE, ownerApproved = true))
        assertFailsWith<IllegalArgumentException> {
            game.perform("test-game", ManaGameAction.BUILD, ownerApproved = true)
        }
    }

    @Test fun futureUpdateRequiresOwnerApprovalBeforeReleaseAndInstall() {
        val updates = ManaFutureUpdateService()
        val idea = updates.capture("Add safe local model update")
        updates.advance(idea.id, ManaUpdateStage.PLANNED)
        updates.advance(idea.id, ManaUpdateStage.BUILDING)
        updates.advance(idea.id, ManaUpdateStage.TESTED)
        assertFailsWith<IllegalArgumentException> {
            updates.advance(idea.id, ManaUpdateStage.OWNER_APPROVED)
        }
        updates.advance(idea.id, ManaUpdateStage.OWNER_APPROVED, ownerApproved = true)
        updates.advance(idea.id, ManaUpdateStage.INSTALLED, ownerApproved = true)
        assertEquals(ManaUpdateStage.INSTALLED, updates.list().single().stage)
    }
    @Test fun futureUpdateIdeasPersistEncryptedAcrossReloadAndDeletionNeedsApproval() {
        val directory = java.nio.file.Files.createTempDirectory("mana-future-updates").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "future.bin")
        val first = ManaFutureUpdateService(
            EncryptedFileManaFutureUpdateStore(
                EncryptedFileManaDiaryStore(file, provider, "mana.future.test")
            )
        )
        val idea = first.capture("Add owner-approved safe MANA update pipeline")
        first.advance(idea.id, ManaUpdateStage.PLANNED)
        assertFalse(String(file.readBytes(), Charsets.UTF_8).contains("owner-approved safe"))
        val reloaded = ManaFutureUpdateService(
            EncryptedFileManaFutureUpdateStore(
                EncryptedFileManaDiaryStore(file, provider, "mana.future.test")
            )
        )
        assertEquals(ManaUpdateStage.PLANNED, reloaded.list().single().stage)
        assertFailsWith<IllegalArgumentException> { reloaded.delete(idea.id, ownerApproved = false) }
        reloaded.delete(idea.id, ownerApproved = true)
        assertTrue(reloaded.list().isEmpty())
        directory.deleteRecursively()
    }

    @Test fun allEncryptedPersonalDomainsPreserveEachOtherInSharedStore() {
        val directory = java.nio.file.Files.createTempDirectory("mana-all-domains").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "shared.bin")
        fun backing() = EncryptedFileManaDiaryStore(file, provider, "mana.all.domains.test")

        val diary = ManaDiaryService(backing())
        val diaryEntry = diary.create("Diary", "Preserve diary")
        val memory = ManaMemoryService(EncryptedFileManaMemoryStore(backing()))
        val memoryEntry = memory.remember("note", "Preserve memory")
        val life = ManaLifeManagerService(EncryptedFileManaLifeTaskStore(backing()))
        val task = life.add("Preserve task")
        val updates = ManaFutureUpdateService(EncryptedFileManaFutureUpdateStore(backing()))
        val idea = updates.capture("Preserve future update")
        val knowledge = ManaAdaptiveKnowledgeService(EncryptedFileManaAdaptiveKnowledgeStore(backing()))
        val knowledgeItem = knowledge.save(
            "Local-first", "https://example.org/local-first", "Preserve adaptive knowledge",
            ownerApproved = true
        )

        val verifyStore = backing()
        assertTrue(verifyStore.readAll().any { it.id == diaryEntry.id })
        assertTrue(verifyStore.readAll().any { it.id == memoryEntry.id })
        assertTrue(verifyStore.readAll().any { it.id == task.id })
        assertTrue(verifyStore.readAll().any { it.id == idea.id })
        assertTrue(verifyStore.readAll().any { it.id == knowledgeItem.id })
        assertEquals(memoryEntry.id, EncryptedFileManaMemoryStore(backing()).readAll().single().id)
        assertEquals(task.id, EncryptedFileManaLifeTaskStore(backing()).readAll().single().id)
        assertEquals(idea.id, EncryptedFileManaFutureUpdateStore(backing()).readAll().single().id)
        assertEquals(knowledgeItem.id, EncryptedFileManaAdaptiveKnowledgeStore(backing()).readAll().single().id)
        directory.deleteRecursively()
    }

    @Test fun independentDiaryServicesMergeCreatesAndHideOtherDomains() {
        val directory = java.nio.file.Files.createTempDirectory("mana-diary-services").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "shared.bin")
        val firstStore = EncryptedFileManaDiaryStore(file, provider, "mana.diary.services.test")
        val secondStore = EncryptedFileManaDiaryStore(file, provider, "mana.diary.services.test")
        val first = ManaDiaryService(firstStore)
        val second = ManaDiaryService(secondStore)

        val firstEntry = first.create("First", "First diary entry")
        val secondEntry = second.create("Second", "Second diary entry")
        val memory = ManaMemoryService(EncryptedFileManaMemoryStore(firstStore))
        val memoryEntry = memory.remember("note", "Private memory")

        assertEquals(setOf(firstEntry.id, secondEntry.id), first.search("").map { it.id }.toSet())
        assertEquals(setOf(firstEntry.id, secondEntry.id), second.search("").map { it.id }.toSet())
        assertTrue(first.search("Private memory").isEmpty())
        assertTrue(firstStore.readAll().any { it.id == memoryEntry.id })
        directory.deleteRecursively()
    }

    @Test fun independentStoreInstancesSerializeAtomicUpdatesForTheSameFile() {
        val directory = java.nio.file.Files.createTempDirectory("mana-shared-lock").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "shared.bin")
        val first = EncryptedFileManaDiaryStore(file, provider, "mana.shared.lock.test")
        val second = EncryptedFileManaDiaryStore(file, provider, "mana.shared.lock.test")
        val now = Instant.parse("2026-12-10T00:00:00Z")
        val entryA = ManaDiaryEntry("domain-a", "A", "A", setOf("mana:test-a"), now, now)
        val entryB = ManaDiaryEntry("domain-b", "B", "B", setOf("mana:test-b"), now, now)
        val start = java.util.concurrent.CountDownLatch(1)
        val done = java.util.concurrent.CountDownLatch(2)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val writerA = Thread {
            try {
                start.await()
                first.updateAll { it + entryA }
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
            } finally { done.countDown() }
        }
        val writerB = Thread {
            try {
                start.await()
                second.updateAll { it + entryB }
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
            } finally { done.countDown() }
        }
        writerA.start()
        writerB.start()
        start.countDown()
        done.await()
        failure.get()?.let { throw it }
        assertEquals(setOf("domain-a", "domain-b"), first.readAll().map { it.id }.toSet())
        directory.deleteRecursively()
    }

    @Test fun independentPersistentServicesMergeLifeFutureAndKnowledgeMutations() {
        val directory = java.nio.file.Files.createTempDirectory("mana-domain-services").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "shared.bin")
        fun backing() = EncryptedFileManaDiaryStore(file, provider, "mana.domain.services.test")

        val lifeA = ManaLifeManagerService(EncryptedFileManaLifeTaskStore(backing()))
        val lifeB = ManaLifeManagerService(EncryptedFileManaLifeTaskStore(backing()))
        val taskA = lifeA.add("Task A")
        val taskB = lifeB.add("Task B")
        assertEquals(setOf(taskA.id, taskB.id), lifeA.list(includeCompleted = true).map { it.id }.toSet())
        lifeB.complete(taskA.id, approvedByUser = true)
        assertTrue(lifeA.list(includeCompleted = true).first { it.id == taskA.id }.completed)

        val updatesA = ManaFutureUpdateService(EncryptedFileManaFutureUpdateStore(backing()))
        val updatesB = ManaFutureUpdateService(EncryptedFileManaFutureUpdateStore(backing()))
        val ideaA = updatesA.capture("Idea A")
        val ideaB = updatesB.capture("Idea B")
        updatesB.advance(ideaA.id, ManaUpdateStage.PLANNED)
        assertEquals(ManaUpdateStage.PLANNED, updatesA.list().first { it.id == ideaA.id }.stage)
        assertEquals(setOf(ideaA.id, ideaB.id), updatesA.list().map { it.id }.toSet())

        val knowledgeA = ManaAdaptiveKnowledgeService(EncryptedFileManaAdaptiveKnowledgeStore(backing()))
        val knowledgeB = ManaAdaptiveKnowledgeService(EncryptedFileManaAdaptiveKnowledgeStore(backing()))
        val itemA = knowledgeA.save("A", "https://example.org/a", "Knowledge A", ownerApproved = true)
        val itemB = knowledgeB.save("B", "https://example.org/b", "Knowledge B", ownerApproved = true)
        assertEquals(setOf(itemA.id, itemB.id), knowledgeA.list().map { it.id }.toSet())
        knowledgeB.forget(itemA.id, ownerApproved = true)
        assertEquals(listOf(itemB.id), knowledgeA.list().map { it.id })

        directory.deleteRecursively()
    }

    @Test fun adaptiveKnowledgeIsEncryptedOwnerApprovedAndSourceBound() {
        val directory = java.nio.file.Files.createTempDirectory("mana-knowledge").toFile()
        val key = diaryKey()
        val provider = ManaSecretKeyProvider { key }
        val file = File(directory, "knowledge.bin")
        val store = EncryptedFileManaAdaptiveKnowledgeStore(
            EncryptedFileManaDiaryStore(file, provider, "mana.knowledge.test")
        )
        val knowledge = ManaAdaptiveKnowledgeService(store)
        assertFailsWith<IllegalArgumentException> {
            knowledge.save("MANA architecture", "https://example.org/mana", "Local-first design notes", ownerApproved = false)
        }
        val longSourceUrl = "https://example.org/mana?ref=" + "x".repeat(400)
        val item = knowledge.save(
            "MANA architecture", longSourceUrl, "Local-first offline design notes",
            ownerApproved = true
        )
        assertFalse(String(file.readBytes(), Charsets.UTF_8).contains("Local-first offline"))
        val reloaded = ManaAdaptiveKnowledgeService(
            EncryptedFileManaAdaptiveKnowledgeStore(
                EncryptedFileManaDiaryStore(file, provider, "mana.knowledge.test")
            )
        )
        assertEquals(item.id, reloaded.search("offline design").single().id)
        assertEquals(longSourceUrl, reloaded.list().single().sourceUrl)
        assertFailsWith<IllegalArgumentException> {
            reloaded.save("Unsafe", "http://example.org", "not https", ownerApproved = true)
        }
        assertFailsWith<IllegalArgumentException> { reloaded.forget(item.id, ownerApproved = false) }
        reloaded.forget(item.id, ownerApproved = true)
        assertTrue(reloaded.list().isEmpty())
        directory.deleteRecursively()
    }


    @Test fun diaryUpdateAndDeleteRecheckExistenceInsideAtomicTransaction() {
        class MutableStore : ManaDiaryStore {
            private var entries = emptyList<ManaDiaryEntry>()
            override fun readAll() = entries.toList()
            override fun writeAll(entries: List<ManaDiaryEntry>) { this.entries = entries.toList() }
        }
        val store = MutableStore()
        val diary = ManaDiaryService(store)
        val entry = diary.create("Original", "Body")
        store.writeAll(emptyList()) // Simulate another service deleting after this instance loaded it.

        assertFailsWith<IllegalStateException> {
            diary.update(entry.id, "Resurrected", "Must not reappear", emptySet())
        }
        assertFailsWith<IllegalArgumentException> {
            diary.delete(entry.id, approvedByUser = true)
        }
        assertTrue(store.readAll().isEmpty())
    }


    @Test fun encryptedDiaryRejectsDuplicateAndBlankEntryIdsBeforeWriting() {
        val directory = java.nio.file.Files.createTempDirectory("mana-diary-identifiers").toFile()
        val key = diaryKey()
        val file = File(directory, "diary.bin")
        val store = EncryptedFileManaDiaryStore(file, ManaSecretKeyProvider { key }, "mana.diary.ids.test")
        val now = Instant.parse("2026-12-10T00:00:00Z")
        fun entry(id: String, title: String) =
            ManaDiaryEntry(id, title, "body", emptySet(), now, now)

        assertFailsWith<IllegalArgumentException> {
            store.writeAll(listOf(entry("same", "A"), entry("same", "B")))
        }
        assertFailsWith<IllegalArgumentException> {
            store.writeAll(listOf(entry("", "Blank ID")))
        }
        assertTrue(store.readAll().isEmpty())
        directory.deleteRecursively()
    }

}
