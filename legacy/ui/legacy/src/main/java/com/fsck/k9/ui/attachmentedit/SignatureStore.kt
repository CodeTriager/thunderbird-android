package com.fsck.k9.ui.attachmentedit

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json

/**
 * Keeps the user's signature and initials on this device only (app-private SharedPreferences). Nothing is synced.
 */
class SignatureStore(context: Context) {
    enum class Slot(val key: String) {
        SIGNATURE("signature"),
        INITIALS("initials"),
    }

    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(slot: Slot): StoredSignature? {
        val raw = preferences.getString(slot.key, null) ?: return null
        return runCatching { json.decodeFromString(StoredSignature.serializer(), raw) }.getOrNull()
    }

    fun save(slot: Slot, signature: StoredSignature) {
        preferences.edit { putString(slot.key, json.encodeToString(StoredSignature.serializer(), signature)) }
    }

    fun deleteAll() {
        preferences.edit { clear() }
    }

    private companion object {
        const val PREFERENCES_NAME = "attachment_edit_signatures"
    }
}
