package com.mana.launcher

import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import org.json.JSONObject

/**
 * Hermes-facing contact lookup. It resolves one supplied phone number locally;
 * it never enumerates or exports the device address book.
 *
 * The capability deliberately has no default grant. Android READ_CONTACTS is
 * checked separately by the platform adapter at invocation time.
 */
internal class ManaContactCapabilityBridge(
    private val contacts: ManaContactLookupPort,
    private val hydra: ManaHydraRegistry
) {
    fun register() {
        hydra.register(object : ManaHydraTool {
            override val id = TOOL_ID
            override val capability = SecurityCapability(OWNER, RESOURCE, SecurityAction.READ)

            override fun execute(input: String): String = lookup(input)
        })
    }

    private fun lookup(input: String): String {
        require(input.length <= MAX_INPUT_CHARS) { "Contact lookup input is too large." }
        val params = if (input.isBlank()) JSONObject() else JSONObject(input)
        val keys = params.keys()
        while (keys.hasNext()) {
            require(keys.next() == "phone") { "Unsupported contact lookup field." }
        }
        require(params.opt("phone") is String) { "Contact lookup phone must be a string." }
        val phone = params.optString("phone").trim()
        require(phone.length in 5..MAX_PHONE_CHARS) {
            "contacts.lookup_phone requires a phone number of 5 to $MAX_PHONE_CHARS characters."
        }
        require(phone.matches(PHONE_PATTERN)) { "Contact lookup phone number has an invalid format." }
        check(contacts.hasPermission()) {
            "Android READ_CONTACTS permission is missing. Open MANA Permissions and grant contact access, then retry."
        }

        val match = contacts.findByPhone(phone)
        return JSONObject()
            .put("found", match != null)
            .put("displayName", match?.displayName?.take(MAX_NAME_CHARS) ?: JSONObject.NULL)
            .put("matchCount", if (match == null) 0 else 1)
            .put("lookup", "single-number-local")
            .put("note", "Only the matched display name is returned; the address book is not enumerated.")
            .toString()
    }

    private companion object {
        const val OWNER = "owner"
        const val TOOL_ID = "contacts.lookup_phone"
        const val RESOURCE = "contacts.lookup"
        const val MAX_INPUT_CHARS = 256
        const val MAX_PHONE_CHARS = 32
        const val MAX_NAME_CHARS = 160
        val PHONE_PATTERN = Regex("[+0-9() .-]{5,32}")
    }
}
