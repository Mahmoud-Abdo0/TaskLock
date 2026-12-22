package com.tasklock.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.tasklock.app.domain.CommitmentMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

@Serializable
data class AppSettings(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val defaultMode: CommitmentMode = CommitmentMode.FLEXIBLE,
    val soundOn: Boolean = true,
    val vibrationOn: Boolean = true,
    val confirmCompletion: Boolean = true,
    val restrictAllApps: Boolean = false,
    val restrictedApps: Set<String> = emptySet(),
    /** Exceptions while [restrictAllApps] is on. */
    val allowedApps: Set<String> = emptySet(),
    val reviewReminder: Boolean = true,
    val reviewMinute: Int = 21 * 60,
    /** Minutes before the next task for one notification, or 0. */
    val upcomingMinutes: Int = 0,
)

/** State that belongs to this device and is never exported. */
data class DeviceState(
    /** The user read the Accessibility disclosure in TaskLock and agreed to it. */
    val accessibilityConsent: Boolean = false,
    /** The user also agreed to the list of visible windows, which closes pop-up and split screen gaps. */
    val windowConsent: Boolean = false,
    val lastReviewDay: Long = 0,
    val focusEndsAt: Long = 0,
    val focusMinutes: Int = 25,
    /** The level whose plant the user has seen. The growth animation plays only above it. -1 is not set yet. */
    val seenLevel: Int = -1,
)

class SettingsStore(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(
        PreferenceDataStoreFactory.create(
            // A corrupt preferences file falls back to defaults. Tasks and points are not stored here.
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { context.preferencesDataStoreFile("settings") },
        ),
    )

    val settings: Flow<AppSettings> = store.data.map(::readSettings).distinctUntilChanged()
    val device: Flow<DeviceState> = store.data.map(::readDevice).distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()
    suspend fun currentDevice(): DeviceState = device.first()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.edit { prefs -> writeSettings(prefs, change(readSettings(prefs))) }
    }

    suspend fun updateDevice(change: (DeviceState) -> DeviceState) {
        store.edit { prefs ->
            val value = change(readDevice(prefs))
            prefs[CONSENT] = value.accessibilityConsent
            prefs[WINDOW_CONSENT] = value.windowConsent
            prefs[LAST_REVIEW] = value.lastReviewDay
            prefs[FOCUS_END] = value.focusEndsAt
            prefs[FOCUS_MINUTES] = value.focusMinutes
            prefs[SEEN_LEVEL] = value.seenLevel
        }
    }

    private fun readSettings(p: Preferences): AppSettings {
        val default = AppSettings()
        return AppSettings(
            theme = enumOr(p[THEME], default.theme),
            defaultMode = enumOr(p[MODE], default.defaultMode),
            soundOn = p[SOUND] ?: default.soundOn,
            vibrationOn = p[VIBRATION] ?: default.vibrationOn,
            confirmCompletion = p[CONFIRM] ?: default.confirmCompletion,
            restrictAllApps = p[RESTRICT_ALL] ?: default.restrictAllApps,
            restrictedApps = p[RESTRICTED] ?: default.restrictedApps,
            allowedApps = p[ALLOWED] ?: default.allowedApps,
            reviewReminder = p[REVIEW] ?: default.reviewReminder,
            reviewMinute = p[REVIEW_MINUTE] ?: default.reviewMinute,
            upcomingMinutes = p[UPCOMING] ?: default.upcomingMinutes,
        )
    }

    private fun writeSettings(p: MutablePreferences, s: AppSettings) {
        p[THEME] = s.theme.name
        p[MODE] = s.defaultMode.name
        p[SOUND] = s.soundOn
        p[VIBRATION] = s.vibrationOn
        p[CONFIRM] = s.confirmCompletion
        p[RESTRICT_ALL] = s.restrictAllApps
        p[RESTRICTED] = s.restrictedApps
        p[ALLOWED] = s.allowedApps
        p[REVIEW] = s.reviewReminder
        p[REVIEW_MINUTE] = s.reviewMinute
        p[UPCOMING] = s.upcomingMinutes
    }

    private fun readDevice(p: Preferences) = DeviceState(
        accessibilityConsent = p[CONSENT] ?: false,
        windowConsent = p[WINDOW_CONSENT] ?: false,
        lastReviewDay = p[LAST_REVIEW] ?: 0,
        focusEndsAt = p[FOCUS_END] ?: 0,
        focusMinutes = p[FOCUS_MINUTES] ?: 25,
        seenLevel = p[SEEN_LEVEL] ?: -1,
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val MODE = stringPreferencesKey("default_mode")
        val SOUND = booleanPreferencesKey("sound")
        val VIBRATION = booleanPreferencesKey("vibration")
        val CONFIRM = booleanPreferencesKey("confirm_completion")
        val RESTRICT_ALL = booleanPreferencesKey("restrict_all")
        val RESTRICTED = stringSetPreferencesKey("restricted_apps")
        val ALLOWED = stringSetPreferencesKey("allowed_apps")
        val REVIEW = booleanPreferencesKey("review_reminder")
        val REVIEW_MINUTE = intPreferencesKey("review_minute")
        val UPCOMING = intPreferencesKey("upcoming_minutes")
        val CONSENT = booleanPreferencesKey("accessibility_consent")
        val WINDOW_CONSENT = booleanPreferencesKey("window_consent")
        val LAST_REVIEW = longPreferencesKey("last_review_day")
        val FOCUS_END = longPreferencesKey("focus_ends_at")
        val FOCUS_MINUTES = intPreferencesKey("focus_minutes")
        val SEEN_LEVEL = intPreferencesKey("seen_level")
    }
}
