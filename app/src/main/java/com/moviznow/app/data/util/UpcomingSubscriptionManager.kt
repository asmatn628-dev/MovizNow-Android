package com.moviznow.app.data.util

import android.content.Context
import android.content.SharedPreferences

object UpcomingSubscriptionManager {

    private const val PREFS_NAME = "moviznow_upcoming_subs"
    private const val KEY_SUBS = "subs_list"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun formatKey(contentId: String, seasonNumber: Int? = null, episodeNumber: Int? = null): String {
        val parts = mutableListOf(contentId.trim())
        if (seasonNumber != null) parts.add("s$seasonNumber")
        if (episodeNumber != null) parts.add("e$episodeNumber")
        return parts.joinToString(":")
    }

    fun isSubscribed(context: Context, contentId: String, seasonNumber: Int? = null, episodeNumber: Int? = null): Boolean {
        val key = formatKey(contentId, seasonNumber, episodeNumber)
        val set = getPrefs(context).getStringSet(KEY_SUBS, emptySet()) ?: emptySet()
        return set.any { it.startsWith(key) }
    }

    fun toggleSubscription(context: Context, contentId: String, seasonNumber: Int? = null, episodeNumber: Int? = null): Boolean {
        val key = formatKey(contentId, seasonNumber, episodeNumber)
        val prefs = getPrefs(context)
        val currentSet = prefs.getStringSet(KEY_SUBS, emptySet())?.toMutableSet() ?: mutableSetOf()

        val existing = currentSet.firstOrNull { it.startsWith(key) }
        val isNowSubscribed = if (existing != null) {
            currentSet.remove(existing)
            false
        } else {
            currentSet.add("$key:0")
            true
        }

        prefs.edit().putStringSet(KEY_SUBS, currentSet).apply()
        return isNowSubscribed
    }

    fun getSubscribedCount(context: Context): Int {
        return getPrefs(context).getStringSet(KEY_SUBS, emptySet())?.size ?: 0
    }
}
