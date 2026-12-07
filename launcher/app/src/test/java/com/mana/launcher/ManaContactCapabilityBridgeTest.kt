package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaHydraCall
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import com.mana.os.core.SecurityGrant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaContactCapabilityBridgeTest {
    private class FakeContacts(
        var permission: Boolean = true,
        var match: ManaContactMatch? = ManaContactMatch(
            contactId = 42L,
            displayName = "Owner approved contact",
            matchedNumber = "+358401234567"
        )
    ) : ManaContactLookupPort {
        var queriedPhone: String? = null

        override fun hasPermission(): Boolean = permission

        override fun findByPhone(phone: String): ManaContactMatch? {
            queriedPhone = phone
            return match
        }
    }

    private fun call(
        hydra: ManaHydraRegistry,
        principal: String = "owner",
        input: String = """{"phone":"+358 40 123 4567"}"""
    ) = hydra.invoke(
        ManaHydraCall(
            toolId = "contacts.lookup_phone",
            principal = principal,
            input = input,
            sensitivity = DataSensitivity.SENSITIVE
        )
    )

    @Test fun lookupToolIsRegisteredButHasNoDefaultGrant() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaContactCapabilityBridge(FakeContacts(), hydra).register()

        assertTrue(hydra.registeredTools().contains("contacts.lookup_phone"))
        val result = runCatching { call(hydra) }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("No explicit grant") == true)
    }

    @Test fun ownerGrantAndAndroidPermissionAreBothRequired() {
        val security = ManaSecurityService()
        val contacts = FakeContacts(permission = false)
        val hydra = ManaHydraRegistry(security)
        ManaContactCapabilityBridge(contacts, hydra).register()
        security.grant(SecurityGrant(SecurityCapability("owner", "contacts.lookup", SecurityAction.READ)))

        val result = runCatching { call(hydra) }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("READ_CONTACTS") == true)
        assertEquals(null, contacts.queriedPhone)
    }

    @Test fun lookupReturnsOnlyMatchedDisplayNameAndNeverTheContactNumberOrId() {
        val security = ManaSecurityService()
        val contacts = FakeContacts()
        val hydra = ManaHydraRegistry(security)
        ManaContactCapabilityBridge(contacts, hydra).register()
        security.grant(SecurityGrant(SecurityCapability("owner", "contacts.lookup", SecurityAction.READ)))

        val result = JSONObject(call(hydra).output)
        assertTrue(result.getBoolean("found"))
        assertEquals("Owner approved contact", result.getString("displayName"))
        assertEquals("single-number-local", result.getString("lookup"))
        assertFalse(result.toString().contains("+358401234567"))
        assertFalse(result.has("contactId"))
        assertEquals("+358 40 123 4567", contacts.queriedPhone)
    }

    @Test fun noMatchDoesNotLeakAnyContactFields() {
        val security = ManaSecurityService()
        val contacts = FakeContacts(match = null)
        val hydra = ManaHydraRegistry(security)
        ManaContactCapabilityBridge(contacts, hydra).register()
        security.grant(SecurityGrant(SecurityCapability("owner", "contacts.lookup", SecurityAction.READ)))

        val result = JSONObject(call(hydra).output)
        assertFalse(result.getBoolean("found"))
        assertEquals(0, result.getInt("matchCount"))
        assertTrue(result.isNull("displayName"))
    }

    @Test fun invalidInputAndUnknownFieldsAreRejectedBeforeContactsQuery() {
        val security = ManaSecurityService()
        val contacts = FakeContacts()
        val hydra = ManaHydraRegistry(security)
        ManaContactCapabilityBridge(contacts, hydra).register()
        security.grant(SecurityGrant(SecurityCapability("owner", "contacts.lookup", SecurityAction.READ)))

        assertTrue(runCatching {
            call(hydra, input = """{"phone":"123","exportAll":true}""")
        }.isFailure)
        assertTrue(runCatching {
            call(hydra, input = """{"phone":"123"}""")
        }.isFailure)
        assertTrue(runCatching {
            call(hydra, input = """{"phone":358401234567}""")
        }.isFailure)
        assertEquals(null, contacts.queriedPhone)
    }

    @Test fun untrustedPrincipalCannotReuseOwnerContactGrant() {
        val security = ManaSecurityService()
        val contacts = FakeContacts()
        val hydra = ManaHydraRegistry(security)
        ManaContactCapabilityBridge(contacts, hydra).register()
        security.grant(SecurityGrant(SecurityCapability("owner", "contacts.lookup", SecurityAction.READ)))

        val result = runCatching { call(hydra, principal = "untrusted-client") }
        assertTrue(result.isFailure)
        assertEquals(null, contacts.queriedPhone)
    }
}
