package com.familyguard.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.familyguard.app.data.model.AppMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "familyguard_prefs")

class AppPrefs(private val context: Context) {

    private val modeKey = stringPreferencesKey("app_mode")
    private val familyIdKey = stringPreferencesKey("family_id")
    private val childIdKey = stringPreferencesKey("child_id")

    val mode: Flow<AppMode?> = context.dataStore.data.map { p ->
        p[modeKey]?.let { runCatching { AppMode.valueOf(it) }.getOrNull() }
    }

    val familyId: Flow<String?> = context.dataStore.data.map { it[familyIdKey] }
    val childId: Flow<String?> = context.dataStore.data.map { it[childIdKey] }

    suspend fun setMode(mode: AppMode) {
        context.dataStore.edit { it[modeKey] = mode.name }
    }

    suspend fun saveLink(familyId: String, childId: String?) {
        context.dataStore.edit {
            it[familyIdKey] = familyId
            if (childId != null) it[childIdKey] = childId
        }
    }

    suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }
}
