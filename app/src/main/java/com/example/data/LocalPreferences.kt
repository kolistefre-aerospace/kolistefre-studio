package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.kolistefreDataStore by preferencesDataStore(name = "kolistefre_local_prefs")

class LocalPreferences(private val context: Context) {
    private val darkModeKey = booleanPreferencesKey("dark_mode")
    private val activeProviderIdKey = stringPreferencesKey("active_provider_id")

    val darkModeFlow: Flow<Boolean> = context.kolistefreDataStore.data.map { prefs ->
        prefs[darkModeKey] ?: true
    }

    val activeProviderIdFlow: Flow<String> = context.kolistefreDataStore.data.map { prefs ->
        prefs[activeProviderIdKey] ?: "builtin_hydrogen"
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.kolistefreDataStore.edit { prefs ->
            prefs[darkModeKey] = enabled
        }
    }

    suspend fun setActiveProviderId(providerId: String) {
        context.kolistefreDataStore.edit { prefs ->
            prefs[activeProviderIdKey] = providerId
        }
    }

    // Provider API tokens are kept strictly on device in DataStore and never uploaded to Firestore.
    suspend fun saveLocalProviderToken(providerId: String, token: String) {
        val key = stringPreferencesKey("provider_token_$providerId")
        context.kolistefreDataStore.edit { prefs ->
            if (token.isBlank()) prefs.remove(key) else prefs[key] = token.trim()
        }
    }

    suspend fun getLocalProviderToken(providerId: String): String? {
        val key = stringPreferencesKey("provider_token_$providerId")
        return context.kolistefreDataStore.data.first()[key]?.takeIf { it.isNotBlank() }
    }
}
