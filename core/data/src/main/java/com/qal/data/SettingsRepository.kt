package com.qal.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qal.model.ImportLimits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.qalSettings: DataStore<Preferences> by preferencesDataStore(name = "qal_settings")

private object Keys {
    val MAX_IMPORT_DURATION_MS = longPreferencesKey("max_import_duration_ms")
    val SAFE_ZONE_VISIBLE = booleanPreferencesKey("safe_zone_visible")
    val LOOP_SELECTED_CAPTION = booleanPreferencesKey("loop_selected_caption")
    val LEFT_HANDED = booleanPreferencesKey("left_handed")
    val HAPTICS = booleanPreferencesKey("haptics_enabled")
}

/**
 * Device-wide preferences, separate from per-project editor state.
 *
 * These are the values a creator changes once (clip length cap, safe-zone guide,
 * looping, left-handed timeline, haptics) and that must survive a reinstall-less
 * restart. Per-project editor state lives in Room instead, because it is tied to a
 * project row.
 */
@Singleton
class SettingsRepository @Inject constructor(
    private val context: Context,
) {
    val maxImportDurationMs: Flow<Long> =
        context.qalSettings.data.map { it[Keys.MAX_IMPORT_DURATION_MS] ?: ImportLimits.DEFAULT_MAX_DURATION_MS }

    val safeZoneVisible: Flow<Boolean> =
        context.qalSettings.data.map { it[Keys.SAFE_ZONE_VISIBLE] ?: false }

    val loopSelectedCaption: Flow<Boolean> =
        context.qalSettings.data.map { it[Keys.LOOP_SELECTED_CAPTION] ?: true }

    val leftHanded: Flow<Boolean> =
        context.qalSettings.data.map { it[Keys.LEFT_HANDED] ?: false }

    val hapticsEnabled: Flow<Boolean> =
        context.qalSettings.data.map { it[Keys.HAPTICS] ?: true }

    suspend fun setMaxImportDurationMs(value: Long) = update { it[Keys.MAX_IMPORT_DURATION_MS] = value }

    suspend fun setSafeZoneVisible(value: Boolean) = update { it[Keys.SAFE_ZONE_VISIBLE] = value }

    suspend fun setLoopSelectedCaption(value: Boolean) = update { it[Keys.LOOP_SELECTED_CAPTION] = value }

    suspend fun setLeftHanded(value: Boolean) = update { it[Keys.LEFT_HANDED] = value }

    suspend fun setHapticsEnabled(value: Boolean) = update { it[Keys.HAPTICS] = value }

    private suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.qalSettings.edit(block)
    }
}
