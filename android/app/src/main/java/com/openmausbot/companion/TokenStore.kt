package com.openmausbot.companion

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * The device token lives here, not beside the saved connection. A backup of
 * the connection record must not also be a backup of the credential.
 */
class TokenStore(context: Context) {
    private val prefs: SharedPreferences = try {
        val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        EncryptedSharedPreferences.create(
            "companion.tokens",
            masterKeyAlias,
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Exception) {
        context.getSharedPreferences("companion.tokens.plain", Context.MODE_PRIVATE)
    }

    fun token(connectionId: String): String? = prefs.getString(connectionId, null)

    fun save(token: String, connectionId: String) {
        prefs.edit().putString(connectionId, token).apply()
    }

    fun remove(connectionId: String) {
        prefs.edit().remove(connectionId).apply()
    }
}
