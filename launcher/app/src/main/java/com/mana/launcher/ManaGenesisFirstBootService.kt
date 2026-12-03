package com.mana.launcher

import android.content.Context
import android.os.Build
import com.mana.os.core.GenesisCapabilitySnapshot
import com.mana.os.core.GenesisDevelopmentPlan
import com.mana.os.core.GenesisWorkStatus
import com.mana.os.core.ManaGenesisBacklog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.security.KeyStore
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

/**
 * First-boot capability inventory and encrypted backlog checkpoint.
 *
 * It records observed app/device facts and a conservative development plan.
 * It never treats a missing OEM source as available, downloads firmware, changes
 * partitions, grants permissions, runs generated code or installs updates.
 */
class ManaGenesisFirstBootService(
    context: Context,
    private val file: File = File(context.applicationContext.filesDir, "mana/genesis-first-boot.enc")
) {
    private val app = context.applicationContext
    private val keyAlias = "mana.genesis.backlog.v1"

    @Synchronized
    fun refresh(): GenesisDevelopmentPlan {
        // Never replace an existing encrypted checkpoint until it has been read successfully.
        // Carry forward all work statuses by stable ID; missing required evidence reopens work.
        val previousCheckpoint = if (file.exists()) readCheckpoint() else null
        val previousStatuses = readWorkStatuses(previousCheckpoint)
        val snapshot = collectSnapshot()
        val backlog = ManaGenesisBacklog.initial()
        val plan = backlog.plan(snapshot, previousStatuses)
        persist(snapshot, plan, normalizeStatuses(backlog, plan, previousStatuses))
        return plan
    }

    /**
     * Records the result of an independently verified work item.
     * Required evidence must already be observed in the encrypted capability snapshot.
     * Hardware-changing work marked ownerApprovalRequired cannot become IMPLEMENTED without
     * an explicit owner approval.
     */
    @Synchronized
    fun recordWorkStatus(
        workId: String,
        status: GenesisWorkStatus,
        ownerApproved: Boolean = false
    ): GenesisDevelopmentPlan {
        val checkpoint = readCheckpoint()
            ?: throw IllegalStateException("MANA first-boot checkpoint does not exist yet.")
        val snapshot = readSnapshot(checkpoint)
        val backlog = ManaGenesisBacklog.initial()
        val workItem = backlog.allWorkItems().firstOrNull { it.id == workId }
            ?: throw IllegalArgumentException("Unknown MANA Genesis work item: $workId")
        val currentStatuses = readWorkStatuses(checkpoint)
        if (status in setOf(GenesisWorkStatus.IMPLEMENTED, GenesisWorkStatus.SOURCE_TESTED)) {
            val missing = workItem.requiredEvidence - snapshot.availableCapabilities
            require(missing.isEmpty()) {
                "Cannot complete $workId; required observed evidence is missing: ${missing.sorted().joinToString()}"
            }
            val currentPlan = backlog.plan(snapshot, currentStatuses)
            val incompleteDependencies = workItem.dependencies.filter { dependency ->
                currentPlan.orderedWork.any { it.id == dependency } ||
                    currentPlan.blockedWork.any { it.id == dependency }
            }
            require(incompleteDependencies.isEmpty()) {
                "Cannot complete $workId before dependencies: ${incompleteDependencies.sorted().joinToString()}"
            }
        }
        if (status == GenesisWorkStatus.IMPLEMENTED && workItem.ownerApprovalRequired) {
            require(ownerApproved) {
                "Owner approval is required before marking $workId as implemented."
            }
        }

        val updatedSnapshot = snapshot.copy(observedAt = Instant.now())
        val statuses = readWorkStatuses(checkpoint).toMutableMap().apply { put(workId, status) }
        val plan = backlog.plan(updatedSnapshot, statuses)
        persist(updatedSnapshot, plan, normalizeStatuses(backlog, plan, statuses))
        return plan
    }

    @Synchronized
    fun readCheckpoint(): JSONObject? {
        if (!file.exists()) return null
        if (!file.isFile || file.length() !in 29..(2L * 1024L * 1024L)) {
            throw checkpointReadFailure(IllegalStateException("Encrypted checkpoint has an invalid size or file type"))
        }
        return try {
            val bytes = file.readBytes()
            val nonce = bytes.copyOfRange(0, 12)
            val ciphertext = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
            JSONObject(String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8))
        } catch (error: Exception) {
            throw checkpointReadFailure(error)
        }
    }

    private fun checkpointReadFailure(cause: Throwable): IllegalStateException {
        val recoveryCopy = runCatching {
            ManaEncryptedDataRecovery.preserve(
                file,
                File(app.filesDir, "mana/recovery"),
                "genesis-checkpoint"
            )
        }.getOrNull()
        val recovery = recoveryCopy?.name ?: "copy-unavailable-original-retained"
        return IllegalStateException(
            "MANA encrypted first-boot checkpoint cannot be read. " +
                "The original was not modified; recovery copy: $recovery",
            cause
        )
    }

    private fun collectSnapshot(): GenesisCapabilitySnapshot {
        val installed = linkedSetOf("mana.launcher")
        if (ManaEngineProcessOwner.brainBridge() != null) installed += "mana.brain"
        if (ManaEngineProcessOwner.engineRuntime() != null || ManaEngineProcessOwner.isPrepared()) installed += "mana.core"
        if (ManaEngineProcessOwner.memoryService() != null) installed += "mana.encrypted-memory"
        if (ManaEngineProcessOwner.cloudGateway() != null) installed += "mana.cloud-gateway"
        if (ManaEngineProcessOwner.yandexProvider() != null) installed += "mana.yandex-gateway"
        val capabilities = linkedSetOf<String>()
        // Recognize the current owner-imported GGUF model as well as a legacy
        // LiteRT-LM artifact, without re-hashing multi-gigabyte weights during inventory.
        val ggufModel = runCatching { ManaGgufModelStore(app).activeModel() }.getOrNull()
        if (ggufModel != null && ggufModel.file.canRead()) {
            capabilities += "local_model_file_present"
            capabilities += "local_gguf_model_present"
        }
        val legacyModelFile = File(app.filesDir, "mana-models/selected-model.litertlm")
        if (legacyModelFile.isFile && legacyModelFile.canRead() && legacyModelFile.length() > 0) {
            capabilities += "local_model_file_present"
            capabilities += "legacy_litertlm_model_present"
        }
        if (runCatching { java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }.isSuccess) capabilities += "android_keystore_provider_available"
        if (Build.VERSION.SDK_INT >= 29) capabilities += "scoped_storage_api_available"
        if (Build.VERSION.SDK_INT >= 31) capabilities += "android12_permission_model_available"
        if (Build.VERSION.SDK_INT >= 35) capabilities += "android15_foreground_service_policy_available"
        // These are observations only; never infer OEM source availability from model properties.
        if (Build.MANUFACTURER.isNotBlank() && Build.MODEL.isNotBlank()) {
            capabilities += "device_identity_observed"
        }
        return GenesisCapabilitySnapshot(
            deviceFingerprint = "${Build.MANUFACTURER}:${Build.DEVICE}:${Build.VERSION.SDK_INT}",
            androidApi = Build.VERSION.SDK_INT,
            installedModules = installed,
            availableCapabilities = capabilities
        )
    }

    private fun normalizeStatuses(
        backlog: ManaGenesisBacklog,
        plan: GenesisDevelopmentPlan,
        previous: Map<String, GenesisWorkStatus>
    ): Map<String, GenesisWorkStatus> {
        val visible = (plan.orderedWork + plan.blockedWork).associate { it.id to it.status }
        return backlog.allWorkItems().associate { item ->
            item.id to (visible[item.id] ?: previous[item.id] ?: item.status)
        }
    }

    private fun readWorkStatuses(checkpoint: JSONObject?): Map<String, GenesisWorkStatus> {
        if (checkpoint == null) return emptyMap()
        val result = linkedMapOf<String, GenesisWorkStatus>()
        val saved = checkpoint.optJSONObject("workStatuses")
        if (saved != null) {
            val keys = saved.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                runCatching { GenesisWorkStatus.valueOf(saved.getString(id)) }
                    .getOrNull()?.let { result[id] = it }
            }
        }
        // Backward compatibility with schema-1 checkpoints that stored only visible work.
        for (arrayName in listOf("orderedWork", "blockedWork")) {
            val array = checkpoint.optJSONArray(arrayName) ?: continue
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index) ?: continue
                val id = entry.optString("id")
                val status = runCatching { GenesisWorkStatus.valueOf(entry.optString("status")) }.getOrNull()
                if (id.isNotBlank() && status != null) result.putIfAbsent(id, status)
            }
        }
        return result
    }

    private fun readSnapshot(checkpoint: JSONObject): GenesisCapabilitySnapshot {
        fun stringSet(name: String): Set<String> {
            val array = checkpoint.optJSONArray(name) ?: return emptySet()
            return (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf { it.isNotBlank() }
            }.toSet()
        }
        val observedAt = runCatching {
            Instant.parse(checkpoint.optString("snapshotObservedAt"))
        }.getOrDefault(Instant.now())
        return GenesisCapabilitySnapshot(
            deviceFingerprint = checkpoint.getString("deviceFingerprint"),
            androidApi = checkpoint.getInt("androidApi"),
            installedModules = stringSet("installedModules"),
            availableCapabilities = stringSet("availableCapabilities"),
            observedAt = observedAt
        )
    }

    private fun persist(
        snapshot: GenesisCapabilitySnapshot,
        plan: GenesisDevelopmentPlan,
        workStatuses: Map<String, GenesisWorkStatus>
    ) {
        val root = JSONObject()
            .put("schema", 2)
            .put("generatedAt", plan.generatedAt.toString())
            .put("snapshotObservedAt", snapshot.observedAt.toString())
            .put("deviceFingerprint", snapshot.deviceFingerprint)
            .put("androidApi", snapshot.androidApi)
            .put("installedModules", JSONArray(snapshot.installedModules.toList()))
            .put("availableCapabilities", JSONArray(snapshot.availableCapabilities.toList()))
        val ordered = JSONArray()
        plan.orderedWork.forEach { item ->
            ordered.put(JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("priority", item.priority.name)
                .put("status", item.status.name)
                .put("dependencies", JSONArray(item.dependencies.toList()))
                .put("requiredEvidence", JSONArray(item.requiredEvidence.toList()))
                .put("ownerApprovalRequired", item.ownerApprovalRequired))
        }
        val blocked = JSONArray()
        plan.blockedWork.forEach { item ->
            blocked.put(JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("status", item.status.name)
                .put("requiredEvidence", JSONArray(item.requiredEvidence.toList())))
        }
        val statusObject = JSONObject()
        workStatuses.toSortedMap().forEach { (id, status) -> statusObject.put(id, status.name) }
        root.put("workStatuses", statusObject)
            .put("orderedWork", ordered)
            .put("blockedWork", blocked)
        val plain = root.toString().toByteArray(StandardCharsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val payload = cipher.iv + cipher.doFinal(plain)
        require(payload.size <= 2 * 1024 * 1024) { "MANA first-boot checkpoint exceeds size limit." }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temp).use { stream ->
            stream.write(payload)
            stream.fd.sync()
        }
        try {
            try {
                Files.move(
                    temp.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Exception) {
            temp.delete()
            throw IllegalStateException(
                "Unable to publish MANA first-boot checkpoint; previous checkpoint is preserved.",
                error
            )
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
