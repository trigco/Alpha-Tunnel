package com.alphatunnel.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.profileDataStore by preferencesDataStore(name = "profiles")

/** Profiles persisted as one JSON document in DataStore (field-level Keystore encryption lands with the lock work in Phase 2). */
class ProfileRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val profilesKey = stringPreferencesKey("profiles_json")
    private val selectedKey = stringPreferencesKey("selected_profile_id")
    private val serializer = ListSerializer(Profile.serializer())

    val profiles: Flow<List<Profile>> = context.profileDataStore.data.map { prefs ->
        val raw = prefs[profilesKey] ?: return@map emptyList()
        runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    val selectedId: Flow<String?> = context.profileDataStore.data.map { it[selectedKey] }

    suspend fun upsert(profile: Profile) {
        context.profileDataStore.edit { prefs ->
            val current = decode(prefs[profilesKey])
            val next = current.filterNot { it.id == profile.id } + profile
            prefs[profilesKey] = json.encodeToString(serializer, next)
            if (prefs[selectedKey] == null) prefs[selectedKey] = profile.id
        }
    }

    suspend fun delete(id: String) {
        context.profileDataStore.edit { prefs ->
            val next = decode(prefs[profilesKey]).filterNot { it.id == id }
            prefs[profilesKey] = json.encodeToString(serializer, next)
            if (prefs[selectedKey] == id) {
                val first = next.firstOrNull()
                if (first != null) prefs[selectedKey] = first.id else prefs.remove(selectedKey)
            }
        }
    }

    suspend fun select(id: String) {
        context.profileDataStore.edit { it[selectedKey] = id }
    }

    private fun decode(raw: String?): List<Profile> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }
}
