package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ManaTaskPlanParserTest {
    @Test fun parsesOnlyExplicitBoundedTaskPlans() {
        val parsed = ManaTaskPlanParser.parse(
            """Here is my plan:
<MANA_PLAN_V1>
objective: Open Wi-Fi settings
step: device.open_settings | PERSONAL | wifi
step: device.open_url | PUBLIC | https://example.com
</MANA_PLAN_V1>"""
        )
        assertEquals("Open Wi-Fi settings", parsed?.objective)
        assertEquals(2, parsed?.steps?.size)
        assertEquals("device.open_settings", parsed?.steps?.first()?.toolId)
        assertEquals(DataSensitivity.PUBLIC, parsed?.steps?.last()?.sensitivity)
    }

    @Test fun ordinaryTextOrMalformedPlansAreNeverExecutable() {
        assertNull(ManaTaskPlanParser.parse("I can help you with that."))
        assertNull(ManaTaskPlanParser.parse("<MANA_PLAN_V1>\nobjective: missing step\n</MANA_PLAN_V1>"))
        assertNull(ManaTaskPlanParser.parse("<MANA_PLAN_V1>\nstep: unknown-tool | SECRET | token\n</MANA_PLAN_V1>"))
        assertNull(ManaTaskPlanParser.parse("<MANA_PLAN_V1>\nobjective: x\nstep: BAD TOOL | PERSONAL | x\n</MANA_PLAN_V1>"))
    }
}
