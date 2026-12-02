package com.mana.rebuild.core.memory

/** Minimal storage boundary; implementations must preserve local-only semantics. */
interface ManaMemoryStorage {
    /** Returns null only when no store exists; corruption/key failures must throw. */
    fun readRecords(): List<ManaMemoryRecord>?
    fun writeRecords(records: List<ManaMemoryRecord>): Boolean
}
