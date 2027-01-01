package com.dailypaper.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalTime

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "daily_paper_prefs")

data class UserPreferences(
    val deliveryHour: Int = 0,
    val deliveryMinute: Int = 0,
    val reminder1Hour: Int = 9,
    val reminder1Minute: Int = 0,
    val reminder2Hour: Int = 14,
    val reminder2Minute: Int = 0,
    val reminder3Hour: Int = 21,
    val reminder3Minute: Int = 0,
    val enabledCategories: Set<String> = DEFAULT_CATEGORIES,
    val minCitations: Int = 100,
    val darkReaderMode: Boolean = false,
    val darkReaderPromptShown: Boolean = false,
    val openAlexApiKey: String = "",
    val debugDayOffset: Int = 0
) {
    val deliveryTime: LocalTime get() = LocalTime.of(deliveryHour, deliveryMinute)
    val reminderTimes: List<LocalTime>
        get() = listOf(
            LocalTime.of(reminder1Hour, reminder1Minute),
            LocalTime.of(reminder2Hour, reminder2Minute),
            LocalTime.of(reminder3Hour, reminder3Minute)
        )

    companion object {
        val DEFAULT_CATEGORIES = setOf("cs.DC", "cs.DB", "cs.AI", "cs.LG")
        val ALL_CATEGORIES = listOf(
            "cs.DC" to "Distributed Computing",
            "cs.DB" to "Databases",
            "cs.AI" to "Artificial Intelligence",
            "cs.LG" to "Machine Learning",
            "cs.OS" to "Operating Systems",
            "cs.NI" to "Networking",
            "cs.IR" to "Information Retrieval",
            "stat.ML" to "Statistical ML"
        )
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DELIVERY_HOUR = intPreferencesKey("delivery_hour")
        val DELIVERY_MINUTE = intPreferencesKey("delivery_minute")
        val REMINDER_1_HOUR = intPreferencesKey("reminder_1_hour")
        val REMINDER_1_MINUTE = intPreferencesKey("reminder_1_minute")
        val REMINDER_2_HOUR = intPreferencesKey("reminder_2_hour")
        val REMINDER_2_MINUTE = intPreferencesKey("reminder_2_minute")
        val REMINDER_3_HOUR = intPreferencesKey("reminder_3_hour")
        val REMINDER_3_MINUTE = intPreferencesKey("reminder_3_minute")
        val ENABLED_CATEGORIES = stringSetPreferencesKey("enabled_categories")
        val MIN_CITATIONS = intPreferencesKey("min_citations")
        val DARK_READER_MODE = booleanPreferencesKey("dark_reader_mode")
        val DARK_READER_PROMPT_SHOWN = booleanPreferencesKey("dark_reader_prompt_shown")
        val OPENALEX_API_KEY = stringPreferencesKey("openalex_api_key")
        val DEBUG_DAY_OFFSET = intPreferencesKey("debug_day_offset")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            deliveryHour = prefs[Keys.DELIVERY_HOUR] ?: 0,
            deliveryMinute = prefs[Keys.DELIVERY_MINUTE] ?: 0,
            reminder1Hour = prefs[Keys.REMINDER_1_HOUR] ?: 9,
            reminder1Minute = prefs[Keys.REMINDER_1_MINUTE] ?: 0,
            reminder2Hour = prefs[Keys.REMINDER_2_HOUR] ?: 14,
            reminder2Minute = prefs[Keys.REMINDER_2_MINUTE] ?: 0,
            reminder3Hour = prefs[Keys.REMINDER_3_HOUR] ?: 21,
            reminder3Minute = prefs[Keys.REMINDER_3_MINUTE] ?: 0,
            enabledCategories = prefs[Keys.ENABLED_CATEGORIES]?.takeIf { it.isNotEmpty() }
                ?: UserPreferences.DEFAULT_CATEGORIES,
            minCitations = prefs[Keys.MIN_CITATIONS] ?: 100,
            darkReaderMode = prefs[Keys.DARK_READER_MODE] ?: false,
            darkReaderPromptShown = prefs[Keys.DARK_READER_PROMPT_SHOWN] ?: false,
            openAlexApiKey = prefs[Keys.OPENALEX_API_KEY] ?: "",
            debugDayOffset = prefs[Keys.DEBUG_DAY_OFFSET] ?: 0
        )
    }

    suspend fun getSnapshot(): UserPreferences = preferencesFlow.first()

    suspend fun setDeliveryTime(hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.DELIVERY_HOUR] = hour
            it[Keys.DELIVERY_MINUTE] = minute
        }
    }

    suspend fun setReminderTime(index: Int, hour: Int, minute: Int) {
        context.dataStore.edit {
            when (index) {
                0 -> {
                    it[Keys.REMINDER_1_HOUR] = hour
                    it[Keys.REMINDER_1_MINUTE] = minute
                }
                1 -> {
                    it[Keys.REMINDER_2_HOUR] = hour
                    it[Keys.REMINDER_2_MINUTE] = minute
                }
                2 -> {
                    it[Keys.REMINDER_3_HOUR] = hour
                    it[Keys.REMINDER_3_MINUTE] = minute
                }
            }
        }
    }

    suspend fun toggleCategory(category: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.ENABLED_CATEGORIES] ?: UserPreferences.DEFAULT_CATEGORIES
            val updated = if (category in current && current.size > 1) {
                current - category
            } else {
                current + category
            }
            prefs[Keys.ENABLED_CATEGORIES] = updated
        }
    }

    suspend fun setMinCitations(minCitations: Int) {
        context.dataStore.edit {
            it[Keys.MIN_CITATIONS] = minCitations.coerceAtLeast(0)
        }
    }

    suspend fun setDarkReaderMode(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.DARK_READER_MODE] = enabled
            it[Keys.DARK_READER_PROMPT_SHOWN] = true
        }
    }

    suspend fun markDarkReaderPromptShown() {
        context.dataStore.edit {
            it[Keys.DARK_READER_PROMPT_SHOWN] = true
        }
    }

    suspend fun setOpenAlexApiKey(key: String) {
        context.dataStore.edit {
            it[Keys.OPENALEX_API_KEY] = key.trim()
        }
    }

    suspend fun incrementDebugDayOffset() {
        context.dataStore.edit {
            val current = it[Keys.DEBUG_DAY_OFFSET] ?: 0
            it[Keys.DEBUG_DAY_OFFSET] = current + 1
        }
    }

    suspend fun resetDebugDayOffset() {
        context.dataStore.edit {
            it[Keys.DEBUG_DAY_OFFSET] = 0
        }
    }
}
