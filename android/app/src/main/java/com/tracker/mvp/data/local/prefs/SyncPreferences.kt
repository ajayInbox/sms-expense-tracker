package com.tracker.mvp.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.syncDataStore: DataStore<Preferences> by preferencesDataStore(name = "sync_preferences")

data class SyncPrefsSnapshot(
    val lastInboxSyncEpochMs: Long = 0L,
    val lastExpensePullIso: String? = null,
    val lastExpensePullAfterId: String? = null,
    val localRulesVersion: Long = 0L,
    val onboardingCompleted: Boolean = false,
    val lastScanScannedCount: Int = 0,
    val lastScanDraftCount: Int = 0,
    val lastScanUnparsedCount: Int = 0,
    val autoDetectSmsEnabled: Boolean = true,
    val trackCreditSmsEnabled: Boolean = true,
    val appThemeMode: String = "SYSTEM"
)

@Singleton
class SyncPreferences @Inject constructor(
    @ApplicationContext context: Context
) {
    private val dataStore = context.syncDataStore

    val preferencesFlow: Flow<SyncPrefsSnapshot> = dataStore.data.map { prefs ->
        SyncPrefsSnapshot(
            lastInboxSyncEpochMs = prefs[LAST_INBOX_SYNC_EPOCH_MS] ?: 0L,
            lastExpensePullIso = prefs[LAST_EXPENSE_PULL_ISO],
            lastExpensePullAfterId = prefs[LAST_EXPENSE_PULL_AFTER_ID],
            localRulesVersion = prefs[LOCAL_RULES_VERSION] ?: 0L,
            onboardingCompleted = prefs[ONBOARDING_COMPLETED] ?: false,
            lastScanScannedCount = prefs[LAST_SCAN_SCANNED] ?: 0,
            lastScanDraftCount = prefs[LAST_SCAN_DRAFTS] ?: 0,
            lastScanUnparsedCount = prefs[LAST_SCAN_UNPARSED] ?: 0,
            autoDetectSmsEnabled = prefs[AUTO_DETECT_SMS_ENABLED] ?: true,
            trackCreditSmsEnabled = prefs[TRACK_CREDIT_SMS_ENABLED] ?: true,
            appThemeMode = prefs[APP_THEME_MODE] ?: "SYSTEM"
        )
    }

    suspend fun snapshot(): SyncPrefsSnapshot = preferencesFlow.first()

    suspend fun setLastInboxSync(epochMs: Long, scanned: Int, drafts: Int, unparsed: Int) {
        dataStore.edit { prefs ->
            prefs[LAST_INBOX_SYNC_EPOCH_MS] = epochMs
            prefs[LAST_SCAN_SCANNED] = scanned
            prefs[LAST_SCAN_DRAFTS] = drafts
            prefs[LAST_SCAN_UNPARSED] = unparsed
        }
    }

    suspend fun setLastExpensePullIso(iso: String?) {
        setLastExpensePullCursor(iso, null)
    }

    suspend fun setLastExpensePullCursor(iso: String?, afterId: String?) {
        dataStore.edit { prefs ->
            if (iso == null) prefs.remove(LAST_EXPENSE_PULL_ISO)
            else prefs[LAST_EXPENSE_PULL_ISO] = iso
            if (afterId == null) prefs.remove(LAST_EXPENSE_PULL_AFTER_ID)
            else prefs[LAST_EXPENSE_PULL_AFTER_ID] = afterId
        }
    }

    suspend fun setLocalRulesVersion(version: Long) {
        dataStore.edit { prefs ->
            prefs[LOCAL_RULES_VERSION] = version
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setAutoDetectSmsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[AUTO_DETECT_SMS_ENABLED] = enabled
        }
    }

    suspend fun setTrackCreditSmsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[TRACK_CREDIT_SMS_ENABLED] = enabled
        }
    }

    suspend fun setAppThemeMode(mode: String) {
        dataStore.edit { prefs ->
            prefs[APP_THEME_MODE] = mode
        }
    }

    suspend fun resetUserSyncCursors() {
        dataStore.edit { prefs ->
            prefs.remove(LAST_EXPENSE_PULL_ISO)
            prefs.remove(LAST_EXPENSE_PULL_AFTER_ID)
            prefs.remove(LAST_INBOX_SYNC_EPOCH_MS)
            prefs.remove(LAST_SCAN_SCANNED)
            prefs.remove(LAST_SCAN_DRAFTS)
            prefs.remove(LAST_SCAN_UNPARSED)
        }
    }

    companion object {
        private val LAST_INBOX_SYNC_EPOCH_MS = longPreferencesKey("last_inbox_sync_epoch_ms")
        private val LAST_EXPENSE_PULL_ISO = stringPreferencesKey("last_expense_pull_iso")
        private val LAST_EXPENSE_PULL_AFTER_ID = stringPreferencesKey("last_expense_pull_after_id")
        private val LOCAL_RULES_VERSION = longPreferencesKey("local_rules_version")
        private val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val LAST_SCAN_SCANNED = intPreferencesKey("last_scan_scanned_count")
        private val LAST_SCAN_DRAFTS = intPreferencesKey("last_scan_draft_count")
        private val LAST_SCAN_UNPARSED = intPreferencesKey("last_scan_unparsed_count")
        private val AUTO_DETECT_SMS_ENABLED = booleanPreferencesKey("auto_detect_sms_enabled")
        private val TRACK_CREDIT_SMS_ENABLED = booleanPreferencesKey("track_credit_sms_enabled")
        private val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
    }
}
