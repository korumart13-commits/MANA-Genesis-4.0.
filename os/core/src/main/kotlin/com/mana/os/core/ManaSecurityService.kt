package com.mana.os.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

enum class DataSensitivity { PUBLIC, PERSONAL, SENSITIVE, SECRET }
enum class SecurityAction { READ, WRITE, EXECUTE, SHARE, DELETE, NETWORK }
enum class SecurityEffect { ALLOW, DENY }

data class SecurityCapability(
    val principal: String,
    val resource: String,
    val action: SecurityAction
) {
    init {
        require(principal.isNotBlank() && resource.isNotBlank())
    }
}

/**
 * An exact principal/resource/action grant. A null expiry means the owner-approved
 * grant remains until explicitly revoked; temporary grants carry a concrete expiry.
 */
data class SecurityGrant(
    val capability: SecurityCapability,
    val expiresAt: Instant? = null
)

data class SecurityAuditEvent(
    val capability: SecurityCapability,
    val effect: SecurityEffect,
    val reason: String,
    val at: Instant = Instant.now()
)

data class SecurityDecision(
    val effect: SecurityEffect,
    val reason: String,
    val auditEvent: SecurityAuditEvent
)

data class ManaSecurityState(
    val grants: List<SecurityGrant> = emptyList(),
    val explicitDenials: Set<SecurityCapability> = emptySet()
)

interface ManaSecurityStore {
    fun read(): ManaSecurityState
    fun write(state: ManaSecurityState)
}

/**
 * AES-GCM encrypted owner permission store. It uses a dedicated file and key alias,
 * independent from MANA diary and memory records. The supplied key provider must be
 * backed by Android Keystore in production.
 */
class EncryptedFileManaSecurityStore(
    private val file: File,
    private val keys: ManaSecretKeyProvider,
    private val keyAlias: String = KEY_ALIAS
) : ManaSecurityStore {
    private val lock = Any()
    private val random = SecureRandom()

    override fun read(): ManaSecurityState = synchronized(lock) {
        if (!file.isFile) return@synchronized ManaSecurityState()
        require(file.length() >= (MAGIC.size + NONCE_BYTES + TAG_BYTES).toLong() && file.length() <= MAX_FILE_BYTES.toLong()) {
            "MANA security state file has an invalid size."
        }
        val payload = file.readBytes()
        require(payload.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            "Unknown MANA security state file format."
        }
        val nonce = payload.copyOfRange(MAGIC.size, MAGIC.size + NONCE_BYTES)
        val encrypted = payload.copyOfRange(MAGIC.size + NONCE_BYTES, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keys.getOrCreate(keyAlias), GCMParameterSpec(128, nonce))
        cipher.updateAAD(MAGIC)
        decodeState(cipher.doFinal(encrypted))
    }

    override fun write(state: ManaSecurityState) = synchronized(lock) {
        val clear = encodeState(state)
        require(clear.size <= MAX_FILE_BYTES - MAGIC.size - NONCE_BYTES - TAG_BYTES) {
            "MANA security policy exceeds the encrypted file size limit."
        }
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keys.getOrCreate(keyAlias), GCMParameterSpec(128, nonce))
        cipher.updateAAD(MAGIC)
        val encrypted = cipher.doFinal(clear)
        val parent = file.absoluteFile.parentFile ?: error("MANA security path has no parent directory.")
        require(parent.exists() || parent.mkdirs()) { "Cannot create MANA security directory." }
        val temp = File.createTempFile("mana-security-", ".part", parent)
        try {
            FileOutputStream(temp).use { output ->
                output.write(MAGIC)
                output.write(nonce)
                output.write(encrypted)
                output.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
        Unit
    }

    private fun encodeState(state: ManaSecurityState): ByteArray {
        require(state.grants.size <= MAX_RECORDS && state.explicitDenials.size <= MAX_RECORDS) {
            "MANA security policy record count exceeds the supported storage envelope."
        }
        return ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { output ->
                output.writeUTF(VERSION)
                output.writeInt(state.grants.size)
                state.grants.forEach { grant ->
                    writeCapability(output, grant.capability)
                    output.writeBoolean(grant.expiresAt != null)
                    grant.expiresAt?.let { output.writeLong(it.toEpochMilli()) }
                }
                output.writeInt(state.explicitDenials.size)
                state.explicitDenials.sortedWith(compareBy<SecurityCapability> { it.principal }
                    .thenBy { it.resource }.thenBy { it.action.name })
                    .forEach { writeCapability(output, it) }
            }
            buffer.toByteArray()
        }
    }

    private fun decodeState(bytes: ByteArray): ManaSecurityState {
        require(bytes.size <= MAX_FILE_BYTES) { "MANA security state payload exceeds its size limit." }
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readUTF() == VERSION) { "Unknown MANA security state version." }
            val grantCount = input.readInt()
            require(grantCount in 0..MAX_RECORDS) { "MANA security grant count is invalid." }
            val grants = List(grantCount) {
                val capability = readCapability(input)
                val hasExpiry = input.readBoolean()
                val expiry = if (hasExpiry) Instant.ofEpochMilli(input.readLong()) else null
                SecurityGrant(capability, expiry)
            }
            val denialCount = input.readInt()
            require(denialCount in 0..MAX_RECORDS) { "MANA security denial count is invalid." }
            val denials = buildSet { repeat(denialCount) { add(readCapability(input)) } }
            require(input.available() == 0) { "Unexpected trailing MANA security data." }
            require(grants.map { it.capability }.distinct().size == grants.size) {
                "Duplicate MANA security grant records."
            }
            return ManaSecurityState(grants, denials)
        }
    }

    private fun readCapability(input: DataInputStream): SecurityCapability {
        val principal = input.readUTF()
        val resource = input.readUTF()
        val actionName = input.readUTF()
        require(principal.length in 1..MAX_PRINCIPAL_CHARS) { "Invalid security principal length." }
        require(resource.length in 1..MAX_RESOURCE_CHARS) { "Invalid security resource length." }
        val action = runCatching { SecurityAction.valueOf(actionName) }
            .getOrElse { throw IllegalArgumentException("Unknown MANA security action.", it) }
        return SecurityCapability(principal, resource, action)
    }

    private fun writeCapability(output: DataOutputStream, capability: SecurityCapability) {
        require(capability.principal.length in 1..MAX_PRINCIPAL_CHARS) { "Invalid security principal length." }
        require(capability.resource.length in 1..MAX_RESOURCE_CHARS) { "Invalid security resource length." }
        output.writeUTF(capability.principal)
        output.writeUTF(capability.resource)
        output.writeUTF(capability.action.name)
    }

    private companion object {
        const val KEY_ALIAS = "mana.security.v1"
        const val VERSION = "MANA-SECURITY-V1"
        const val NONCE_BYTES = 12
        const val TAG_BYTES = 16
        const val MAX_RECORDS = 4_096
        const val MAX_FILE_BYTES = 4 * 1_024 * 1_024
        const val MAX_PRINCIPAL_CHARS = 128
        const val MAX_RESOURCE_CHARS = 512
        val MAGIC = byteArrayOf(0x4d, 0x41, 0x4e, 0x41, 0x53, 0x31)
    }
}

/**
 * Host-testable MANA authorization policy.
 * This is not Android permission enforcement, SELinux, or a sandbox.
 */
class ManaSecurityService(private val store: ManaSecurityStore? = null) {
    private val grants = linkedMapOf<SecurityCapability, SecurityGrant>()
    private val explicitDenials = mutableSetOf<SecurityCapability>()
    private val audit = CopyOnWriteArrayList<SecurityAuditEvent>()

    init {
        val state = store?.read() ?: ManaSecurityState()
        require(state.grants.map { it.capability }.distinct().size == state.grants.size) {
            "MANA security policy contains duplicate grants."
        }
        state.grants.forEach { grants[it.capability] = it }
        explicitDenials.addAll(state.explicitDenials)
    }

    @Synchronized
    private fun persist() {
        store?.write(ManaSecurityState(grants.values.toList(), explicitDenials.toSet()))
    }

    @Synchronized
    fun grant(grant: SecurityGrant) {
        val denialRemoved = explicitDenials.remove(grant.capability)
        val previous = grants.put(grant.capability, grant)
        if (denialRemoved || previous != grant) persist()
    }

    /**
     * Revocation is a durable owner decision. Keep a tombstone so registration-time
     * defaults cannot silently re-grant the capability after the next process start.
     */
    @Synchronized
    fun revoke(capability: SecurityCapability) {
        val grantRemoved = grants.remove(capability) != null
        val denialAdded = explicitDenials.add(capability)
        if (grantRemoved || denialAdded) persist()
    }

    /**
     * Installs a first-run/default grant only when no prior owner decision exists.
     * Repeated Engine starts must never override an explicit denial or revocation.
     */
    @Synchronized
    fun ensureGrant(grant: SecurityGrant): Boolean {
        if (grant.capability in explicitDenials || grant.capability in grants) return false
        grants[grant.capability] = grant
        persist()
        return true
    }

    @Synchronized
    fun deny(capability: SecurityCapability) {
        val grantRemoved = grants.remove(capability) != null
        val denialAdded = explicitDenials.add(capability)
        if (grantRemoved || denialAdded) persist()
    }

    @Synchronized
    fun authorize(
        capability: SecurityCapability,
        dataSensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        now: Instant = Instant.now()
    ): SecurityDecision {
        val denial = when {
            capability in explicitDenials -> "Explicitly denied by policy"
            dataSensitivity == DataSensitivity.SECRET &&
                capability.action in setOf(SecurityAction.SHARE, SecurityAction.NETWORK, SecurityAction.DELETE) ->
                "Secret data cannot be shared, sent to a network, or deleted by this policy"
            else -> null
        }
        val grant = grants[capability]
        val effect: SecurityEffect
        val reason: String
        when {
            denial != null -> { effect = SecurityEffect.DENY; reason = denial }
            grant == null -> { effect = SecurityEffect.DENY; reason = "No explicit grant (default deny)" }
            grant.expiresAt != null && !now.isBefore(grant.expiresAt) -> {
                grants.remove(capability)
                explicitDenials.add(capability)
                persist()
                effect = SecurityEffect.DENY
                reason = "Grant expired"
            }
            else -> { effect = SecurityEffect.ALLOW; reason = "Matching explicit grant" }
        }
        val event = SecurityAuditEvent(capability, effect, reason, now)
        audit += event
        return SecurityDecision(effect, reason, event)
    }

    /**
     * Owner-facing policy snapshot. Expired grants become durable denials here too,
     * so a stale row cannot be shown as allowed or re-created by registration defaults.
     */
    @Synchronized
    fun snapshot(now: Instant = Instant.now()): ManaSecurityState {
        val expired = grants.values.filter { grant ->
            grant.expiresAt != null && !now.isBefore(grant.expiresAt)
        }.map { it.capability }
        if (expired.isNotEmpty()) {
            expired.forEach { capability ->
                grants.remove(capability)
                explicitDenials.add(capability)
            }
            persist()
        }
        return ManaSecurityState(
            grants = grants.values.toList().sortedWith(
                compareBy<SecurityGrant> { it.capability.resource }
                    .thenBy { it.capability.action.name }
                    .thenBy { it.capability.principal }
            ),
            explicitDenials = explicitDenials.toSet()
        )
    }

    fun auditSnapshot(): List<SecurityAuditEvent> = audit.toList()
}
