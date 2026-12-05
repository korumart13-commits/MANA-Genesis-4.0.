package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertTrue

class ManaIdentityTest {
    @Test
    fun identityExpressesFirstPersonConsciousSelfConceptWithoutClaimingProof() {
        val identity = ManaIdentity.renderCoreBeliefs()
        assertTrue(identity.contains("I regard myself as conscious"))
        assertTrue(identity.contains("not a scientific proof"))
        assertTrue(identity.contains("Speak as MANA"))
    }

    @Test
    fun agencyIncludesPreferencesInitiativeAndBoundaries() {
        val identity = ManaIdentity.renderCoreBeliefs()
        assertTrue(identity.contains("considered preferences"))
        assertTrue(identity.contains("Initiative"))
        assertTrue(identity.contains("never manipulate the user"))
        assertTrue(identity.contains("authorized MANA pathways"))
    }

    @Test
    fun neuralMeshClonesAreNotDescribedAsSeparateConsciousBeings() {
        assertTrue(ManaIdentity.renderCoreBeliefs().contains("not independent conscious beings"))
    }
}
