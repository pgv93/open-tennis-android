package ru.opentennisclub.crm

import android.content.Context

object WidgetStore {
    private const val PREFS = "otc_widget_prefs"
    private const val KEY_TOKEN = "widget_token"
    private const val KEY_CACHE_JSON = "cached_json"
    private const val KEY_OFFLINE = "is_offline"
    private const val KEY_THEME_MODE = "theme_mode"

    const val THEME_DYNAMIC = "dynamic"
    const val THEME_BRAND = "brand"

    const val API_BASE = "https://opentennis-club.ru/crm/api.php"
    const val CRM_URL = "https://opentennis-club.ru/crm/"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun extractToken(input: String): String {
        val trimmed = input.trim()
        val match = Regex("token=([a-fA-F0-9]{16,64})").find(trimmed)
        if (match != null) return match.groupValues[1]
        return trimmed.replace(Regex("[^a-fA-F0-9]"), "")
    }

    fun getToken(context: Context): String =
        prefs(context).getString(KEY_TOKEN, "") ?: ""

    fun saveToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY_TOKEN, token.trim()).apply()
    }

    fun getThemeMode(context: Context): String =
        prefs(context).getString(KEY_THEME_MODE, THEME_DYNAMIC) ?: THEME_DYNAMIC

    fun isDynamicTheme(context: Context): Boolean =
        getThemeMode(context) == THEME_DYNAMIC

    fun saveThemeMode(context: Context, mode: String) {
        val safe = if (mode == THEME_BRAND) THEME_BRAND else THEME_DYNAMIC
        prefs(context).edit().putString(KEY_THEME_MODE, safe).apply()
    }

    fun getCachedJson(context: Context): String? =
        prefs(context).getString(KEY_CACHE_JSON, null)

    fun saveCachedJson(context: Context, json: String, offline: Boolean) {
        prefs(context).edit()
            .putString(KEY_CACHE_JSON, json)
            .putBoolean(KEY_OFFLINE, offline)
            .apply()
    }

    fun setOffline(context: Context, offline: Boolean) {
        prefs(context).edit().putBoolean(KEY_OFFLINE, offline).apply()
    }

    fun isOffline(context: Context): Boolean =
        prefs(context).getBoolean(KEY_OFFLINE, false)
}
