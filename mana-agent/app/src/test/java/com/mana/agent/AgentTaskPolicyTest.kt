package com.mana.agent

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AgentTaskPolicyTest {
    private val allowed = setOf("com.example.reader")

    @Test fun allowsSimpleTapOnlyAfterUserOptIn() {
        assertNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.example.reader", "Open library", false, true, allowed
        ))
    }

    @Test fun rejectsTaskRequiringConfirmation() {
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.example.reader", "Open library", true, true, allowed
        ))
    }

    @Test fun rejectsUnlistedPackage() {
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.other.app", "Open library", false, true, allowed
        ))
    }

    @Test fun rejectsFinancialAndDestructiveActions() {
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.example.reader", "Pay now", false, true, allowed
        ))
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.bank.mobile", "Open", false, true, setOf("com.bank.mobile")
        ))
    }

    @Test fun onlyAllowsKnownNavigationLabelsForAutomaticTaps() {
        assertNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.example.reader", "Open library", false, true, allowed
        ))
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.example.reader", "OK", false, true, allowed
        ))
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.example.reader", "Allow", false, true, allowed
        ))
    }

    @Test fun rejectsUnsupportedActionsAndDisabledAutomation() {
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "launch_shell", "com.example.reader", "x", false, true, allowed
        ))
        assertNotNull(AgentTaskPolicy.rejectionReason(
            "tap_text", "com.example.reader", "Open", false, false, allowed
        ))
    }
}
