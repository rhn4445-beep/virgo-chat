package com.virgo.chat.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DeviceContact(
    val name: String,
    val phoneE164: String,
    val matchKey: String
)

object DeviceContactsHelper {
    fun normalizePhoneKey(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length >= 10) digits.takeLast(10) else raw.trim().lowercase()
    }

    fun formatE164(raw: String, defaultCountryCode: String = "+91"): String {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return trimmed.lowercase()
        return when {
            trimmed.startsWith("+") -> "+$digits"
            digits.length == 10 -> "$defaultCountryCode$digits"
            digits.length == 11 && digits.startsWith("0") -> "$defaultCountryCode${digits.drop(1)}"
            else -> "+$digits"
        }
    }

    fun resolveDisplayName(userId: String, dbDisplayName: String, nameMap: Map<String, String>): String {
        val key = normalizePhoneKey(userId)
        return nameMap[key]?.takeIf { it.isNotBlank() }
            ?: dbDisplayName.takeIf { it.isNotBlank() && !it.equals(userId, ignoreCase = true) }
            ?: userId
    }

    suspend fun loadDeviceContacts(context: Context): List<DeviceContact> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return@withContext emptyList()
        }
        val map = LinkedHashMap<String, DeviceContact>()
        runCatching {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val proj = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(uri, proj, null, null, "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC")?.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext()) {
                    val name = if (nameIdx >= 0) c.getString(nameIdx)?.trim().orEmpty() else ""
                    val num = if (numIdx >= 0) c.getString(numIdx)?.trim().orEmpty() else ""
                    if (name.isNotBlank() && num.isNotBlank()) {
                        val key = normalizePhoneKey(num)
                        if (key.isNotBlank() && !map.containsKey(key)) {
                            map[key] = DeviceContact(name = name, phoneE164 = formatE164(num), matchKey = key)
                        }
                    }
                }
            }
        }
        map.values.toList()
    }
}
