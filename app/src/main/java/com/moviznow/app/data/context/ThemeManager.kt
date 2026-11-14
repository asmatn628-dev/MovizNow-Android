package com.moviznow.app.data.context

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(val key: String, val title: String) {
    SYSTEM("system", "System Default"),
    DARK("dark", "Dark Cinema Mode"),
    LIGHT("light", "Light Mode");

    companion object {
        fun fromKey(key: String): AppThemeMode {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SYSTEM
        }
    }
}

class ThemeManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("moviznow_theme_prefs", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(
        AppThemeMode.fromKey(prefs.getString("theme_mode", AppThemeMode.SYSTEM.key) ?: AppThemeMode.SYSTEM.key)
    )
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: AppThemeMode) {
        _themeMode.value = mode
        prefs.edit().putString("theme_mode", mode.key).apply()
    }

    fun isDark(systemInDark: Boolean): Boolean {
        return when (_themeMode.value) {
            AppThemeMode.DARK -> true
            AppThemeMode.LIGHT -> false
            AppThemeMode.SYSTEM -> systemInDark
        }
    }
}
