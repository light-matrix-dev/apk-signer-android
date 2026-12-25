package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.SignatureSchemeSelection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class AppThemeMode {
    FOLLOW_SYSTEM,
    LIGHT,
    DARK
}

private val Context.lightSignDataStore by preferencesDataStore(name = "light_sign_prefs")

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val V1_ENABLED = booleanPreferencesKey("default_v1_enabled")
        val V2_ENABLED = booleanPreferencesKey("default_v2_enabled")
        val V3_ENABLED = booleanPreferencesKey("default_v3_enabled")
        val THEME_MODE = stringPreferencesKey("app_theme_mode")
        val OUTPUT_A_TREE_URI = stringPreferencesKey("output_a_tree_uri")
        val OUTPUT_A_LABEL = stringPreferencesKey("output_a_label")
        val BACKUP_B_TREE_URI = stringPreferencesKey("backup_b_tree_uri")
        val BACKUP_B_LABEL = stringPreferencesKey("backup_b_label")
        val BACKUP_B_ENABLED = booleanPreferencesKey("backup_b_enabled")
    }

    val defaultSchemes: Flow<SignatureSchemeSelection> = context.lightSignDataStore.data.map { prefs ->
        SignatureSchemeSelection(
            v1Enabled = prefs[Keys.V1_ENABLED] ?: true,
            v2Enabled = prefs[Keys.V2_ENABLED] ?: true,
            v3Enabled = prefs[Keys.V3_ENABLED] ?: true
        )
    }

    val themeMode: Flow<AppThemeMode> = context.lightSignDataStore.data.map { prefs ->
        val raw = prefs[Keys.THEME_MODE]
        runCatching { if (raw != null) AppThemeMode.valueOf(raw) else AppThemeMode.FOLLOW_SYSTEM }
            .getOrDefault(AppThemeMode.FOLLOW_SYSTEM)
    }

    val outputATreeUri: Flow<String?> = context.lightSignDataStore.data.map { it[Keys.OUTPUT_A_TREE_URI] }
    val outputALabel: Flow<String?> = context.lightSignDataStore.data.map { it[Keys.OUTPUT_A_LABEL] }
    val backupBTreeUri: Flow<String?> = context.lightSignDataStore.data.map { it[Keys.BACKUP_B_TREE_URI] }
    val backupBLabel: Flow<String?> = context.lightSignDataStore.data.map { it[Keys.BACKUP_B_LABEL] }
    val backupBEnabled: Flow<Boolean> = context.lightSignDataStore.data.map { it[Keys.BACKUP_B_ENABLED] ?: true }

    suspend fun updateDefaultSchemes(selection: SignatureSchemeSelection) {
        context.lightSignDataStore.edit { prefs ->
            prefs[Keys.V1_ENABLED] = selection.v1Enabled
            prefs[Keys.V2_ENABLED] = selection.v2Enabled
            prefs[Keys.V3_ENABLED] = selection.v3Enabled
        }
    }

    suspend fun updateThemeMode(mode: AppThemeMode) {
        context.lightSignDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun updateOutputATree(uriString: String?, label: String?) {
        context.lightSignDataStore.edit { prefs ->
            if (uriString == null) {
                prefs.remove(Keys.OUTPUT_A_TREE_URI)
                prefs.remove(Keys.OUTPUT_A_LABEL)
            } else {
                prefs[Keys.OUTPUT_A_TREE_URI] = uriString
                prefs[Keys.OUTPUT_A_LABEL] = label ?: uriString
            }
        }
    }

    suspend fun updateBackupBTree(uriString: String?, label: String?) {
        context.lightSignDataStore.edit { prefs ->
            if (uriString == null) {
                prefs.remove(Keys.BACKUP_B_TREE_URI)
                prefs.remove(Keys.BACKUP_B_LABEL)
            } else {
                prefs[Keys.BACKUP_B_TREE_URI] = uriString
                prefs[Keys.BACKUP_B_LABEL] = label ?: uriString
            }
        }
    }

    suspend fun updateBackupBEnabled(enabled: Boolean) {
        context.lightSignDataStore.edit { prefs ->
            prefs[Keys.BACKUP_B_ENABLED] = enabled
        }
    }
}
