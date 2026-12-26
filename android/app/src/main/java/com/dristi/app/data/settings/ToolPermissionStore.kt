package com.dristi.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dristi.app.domain.tools.ToolPermissionGate
import com.dristi.app.domain.tools.ToolPermissions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.toolPermissionsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dristi_tool_permissions",
)

class ToolPermissionStore(
    private val context: Context,
) : ToolPermissionGate {
    private val keySeeded = booleanPreferencesKey("seeded")
    private val keyPhaseCMigrated = booleanPreferencesKey("phase_c_defaults_v1")
    private val keyEnabledIds = stringSetPreferencesKey("enabled_ids")

    val enabledIds: Flow<Set<String>> = context.toolPermissionsDataStore.data.map { prefs ->
        val base = if (prefs[keySeeded] == true) {
            prefs[keyEnabledIds].orEmpty()
        } else {
            ToolPermissions.defaultEnabledIds()
        }
        if (prefs[keyPhaseCMigrated] == true) {
            base
        } else {
            base + ToolPermissions.phaseCDefaultOnIds
        }
    }

    override suspend fun isEnabled(permissionId: String): Boolean =
        permissionId == ToolPermissions.NONE || permissionId in enabledIds.first()

    suspend fun applyPhaseCMigrationIfNeeded() {
        context.toolPermissionsDataStore.edit { prefs ->
            if (prefs[keyPhaseCMigrated] == true) return@edit
            val current = if (prefs[keySeeded] == true) {
                prefs[keyEnabledIds].orEmpty()
            } else {
                ToolPermissions.defaultEnabledIds()
            }
            prefs[keySeeded] = true
            prefs[keyPhaseCMigrated] = true
            prefs[keyEnabledIds] = current + ToolPermissions.phaseCDefaultOnIds
        }
    }

    suspend fun setEnabled(permissionId: String, enabled: Boolean) {
        context.toolPermissionsDataStore.edit { prefs ->
            val current = if (prefs[keySeeded] == true) {
                val raw = prefs[keyEnabledIds].orEmpty()
                if (prefs[keyPhaseCMigrated] == true) raw else raw + ToolPermissions.phaseCDefaultOnIds
            } else {
                ToolPermissions.defaultEnabledIds()
            }
            prefs[keySeeded] = true
            prefs[keyPhaseCMigrated] = true
            prefs[keyEnabledIds] = if (enabled) current + permissionId else current - permissionId
        }
    }
}
