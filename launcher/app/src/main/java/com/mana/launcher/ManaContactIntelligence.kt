package com.mana.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.net.Uri

data class ManaContactSummary(
    val contactId: Long,
    val displayName: String,
    val phoneNumbers: List<String>
)

data class ManaContactMatch(
    val contactId: Long,
    val displayName: String,
    val matchedNumber: String
)

/** Local-only contact lookup. No contact data is uploaded or sent to cloud providers. */
class ManaContactIntelligence(private val context: Context) {
    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun findByPhone(phone: String): ManaContactMatch? {
        if (!hasPermission()) throw SecurityException("READ_CONTACTS permission has not been granted")
        val normalized = phone.filter { it.isDigit() || it == '+' }
        require(normalized.length >= 5) { "Phone number is too short" }
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(normalized))
        val projection = arrayOf(
            ContactsContract.PhoneLookup._ID,
            ContactsContract.PhoneLookup.DISPLAY_NAME,
            ContactsContract.PhoneLookup.NUMBER
        )
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                return ManaContactMatch(
                    contactId = cursor.getLong(cursor.getColumnIndexOrThrow(ContactsContract.PhoneLookup._ID)),
                    displayName = cursor.getString(cursor.getColumnIndexOrThrow(ContactsContract.PhoneLookup.DISPLAY_NAME)).orEmpty(),
                    matchedNumber = cursor.getString(cursor.getColumnIndexOrThrow(ContactsContract.PhoneLookup.NUMBER)).orEmpty()
                )
            }
        }
        return null
    }

    /**
     * Searches the on-device Contacts Provider. Results are returned to the caller only;
     * this class does not cache, upload, or persist contact data.
     */
    fun search(query: String, limit: Int = 30): List<ManaContactSummary> {
        if (!hasPermission()) throw SecurityException("READ_CONTACTS permission has not been granted")
        val term = query.trim()
        require(term.isNotEmpty()) { "Search query is empty" }
        val safeLimit = limit.coerceIn(1, 50)
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(term))
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.HAS_PHONE_NUMBER
        )
        val results = ArrayList<ManaContactSummary>()
        val seen = HashSet<Long>()
        context.contentResolver.query(
            uri,
            projection,
            null,
            null,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            val hasPhoneColumn = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.HAS_PHONE_NUMBER)
            while (cursor.moveToNext() && results.size < safeLimit) {
                val id = cursor.getLong(idColumn)
                if (!seen.add(id)) continue
                val name = cursor.getString(nameColumn).orEmpty().ifBlank { "Без имени" }
                val phones = if (cursor.getInt(hasPhoneColumn) != 0) phoneNumbersFor(id) else emptyList()
                results.add(ManaContactSummary(id, name, phones))
            }
        }
        return results
    }

    private fun phoneNumbersFor(contactId: Long): List<String> {
        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
        val numbers = LinkedHashSet<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?",
            arrayOf(contactId.toString()),
            ContactsContract.CommonDataKinds.Phone.IS_PRIMARY + " DESC"
        )?.use { cursor ->
            val numberColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && numbers.size < 4) {
                cursor.getString(numberColumn)?.takeIf { it.isNotBlank() }?.let(numbers::add)
            }
        }
        return numbers.toList()
    }
}
