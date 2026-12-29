package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore by preferencesDataStore(name = "aegis_ai_vault")

data class VaultSettings(
    val apiKey: String = "",
    val endpointUrl: String = "https://api.openai.com/v1",
    val model: String = "gpt-4o-mini",
    val offlineFallbackEnabled: Boolean = true,
) {
    val isKeyConfigured: Boolean
        get() = apiKey.trim().length >= 8

    val maskedKey: String
        get() {
            val trimmed = apiKey.trim()
            if (trimmed.length < 8) return "No registrada"
            return "${trimmed.take(4)}••••${trimmed.takeLast(3)}"
        }
}

class VaultPreferences(private val context: Context) {
    private object Keys {
        val API_KEY = stringPreferencesKey("vault_api_key")
        val ENDPOINT_URL = stringPreferencesKey("vault_endpoint_url")
        val MODEL = stringPreferencesKey("vault_model")
        val OFFLINE_FALLBACK = booleanPreferencesKey("vault_offline_fallback")
    }

    val settingsFlow: Flow<VaultSettings> = context.vaultDataStore.data.map { prefs ->
        VaultSettings(
            apiKey = prefs[Keys.API_KEY] ?: "",
            endpointUrl = prefs[Keys.ENDPOINT_URL] ?: "https://api.openai.com/v1",
            model = prefs[Keys.MODEL] ?: "gpt-4o-mini",
            offlineFallbackEnabled = prefs[Keys.OFFLINE_FALLBACK] ?: true,
        )
    }

    suspend fun saveCredentials(
        apiKey: String,
        endpointUrl: String,
        model: String,
        offlineFallback: Boolean,
    ) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.API_KEY] = apiKey.trim()
            prefs[Keys.ENDPOINT_URL] = endpointUrl.trim().ifEmpty { "https://api.openai.com/v1" }
            prefs[Keys.MODEL] = model.trim().ifEmpty { "gpt-4o-mini" }
            prefs[Keys.OFFLINE_FALLBACK] = offlineFallback
        }
    }

    suspend fun clearKey() {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.API_KEY] = ""
        }
    }
}
