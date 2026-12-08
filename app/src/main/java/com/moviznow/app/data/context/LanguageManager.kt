package com.moviznow.app.data.context

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppLanguage(val code: String, val displayName: String) {
    EN("en", "English"),
    UR_ROMAN("ur-roman", "Roman Urdu"),
    UR("ur", "اردو");

    companion object {
        fun fromCode(code: String): AppLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN
        }
    }
}

class LanguageManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("moviznow_language_prefs", Context.MODE_PRIVATE)

    private val _currentLanguage = MutableStateFlow(
        AppLanguage.fromCode(prefs.getString("app_language", AppLanguage.EN.code) ?: AppLanguage.EN.code)
    )
    val currentLanguage: StateFlow<AppLanguage> = _currentLanguage.asStateFlow()

    fun setLanguage(lang: AppLanguage) {
        _currentLanguage.value = lang
        prefs.edit().putString("app_language", lang.code).apply()
    }

    fun t(key: String): String {
        val lang = _currentLanguage.value
        if (lang == AppLanguage.EN) return key
        val entry = dictionary[key] ?: return key
        return when (lang) {
            AppLanguage.UR_ROMAN -> entry.first
            AppLanguage.UR -> entry.second
            AppLanguage.EN -> key
        }
    }

    fun getString(key: String): String = t(key)

    // High performance in-memory dictionary (key -> Pair(Roman Urdu, Urdu))
    private val dictionary: Map<String, Pair<String, String>> = mapOf(
        "Home" to Pair("Ghar", "ہوم"),
        "Movie Details" to Pair("Movie ki tafseel", "مووی کی تفصیلات"),
        "Cart" to Pair("Tohfa", "کارٹ"),
        "Top Up" to Pair("Top Up", "ٹاپ اپ"),
        "Alerts" to Pair("Alerts", "الرٹس"),
        "Settings" to Pair("Settings", "سیٹنگز"),
        "Profile" to Pair("Profile", "پروفائل"),
        "Watch Later" to Pair("Baad mein dekhein", "بعد میں دیکھیں"),
        "Favorites" to Pair("Pasandida", "پسندیدہ"),
        "Search" to Pair("Talash karein", "تلاش کریں"),
        "Logout" to Pair("Logout", "لاگ آؤٹ"),
        "Membership" to Pair("Membership", "ممبرشپ"),
        "Synopsis" to Pair("Khulasa", "خلاصہ"),
        "Recommended" to Pair("Sifarish karda", "سفارش کردہ"),
        "Cast" to Pair("Cast", "کاسٹ"),
        "Download & Play" to Pair("Download aur play karein", "ڈاؤن لوڈ اور پلے"),
        "Movies" to Pair("Movies", "موویز"),
        "Web Series" to Pair("Web Series", "ویب سیریز"),
        "Free Movies" to Pair("Muft Movies", "مفت موویز"),
        "Reviews" to Pair("Reviews", "جائزے"),
        "About" to Pair("Hamare baaray mein", "ہمارے بارے میں"),
        "Contact" to Pair("Rabta", "رابطہ کریں"),
        "Play" to Pair("Chalaein", "چلائیں"),
        "Trailer" to Pair("Trailer", "ٹریلر"),
        "Sample" to Pair("Sample", "نمونہ"),
        "Watched" to Pair("Dekha Huwa", "دیکھ لیا"),
        "Restricted" to Pair("Mehdood", "محدود"),
        "Pending" to Pair("Baaki", "زیر التوا"),
        "Sign in required" to Pair("Sign in Zaroori Hai", "سائن ان ضروری ہے"),
        "Log In" to Pair("Log In Karein", "لاگ ان کریں"),
        "Get Membership" to Pair("Membership lein", "ممبرشپ حاصل کریں"),
        "Close" to Pair("Band karein", "بند کریں"),
        "Copy Link" to Pair("Link Copy Karein", "لنک کاپی کریں"),
        "Download" to Pair("Download Karein", "ڈاؤن لوڈ کریں"),
        "Trending" to Pair("Trending", "ٹرینڈنگ"),
        "Newly Added" to Pair("Naya Shamil Shuda", "نیا شامل شدہ"),
        "Curated Collections" to Pair("Khas Collections", "منتخب مجموعے"),
        "Coming Soon" to Pair("Jald Aa Raha Hai", "جلد آرہا ہے"),
        "OTT Releases" to Pair("OTT Releases", "او ٹی ٹی ریلیز"),
        "Contact Support" to Pair("WhatsApp, Telegram & FAQs", "سپورٹ سے رابطہ کریں"),
        "Order Now - PKR 50" to Pair("Abhi order karein - PKR 50", "ابھی آرڈر کریں - 50 روپے"),
        "Buy Membership" to Pair("Membership khareedein", "ممبرشپ خریدیں"),
        "Renew Now" to Pair("Abhi Renew karein", "ابھی تجدید کریں"),
        "Refreshing..." to Pair("Refresh ho raha hai...", "ریفریش ہو رہا ہے..."),
        "Loading Data..." to Pair("Data load ho raha hai...", "ڈیٹا لوڈ ہو رہا ہے..."),
        "Loaded All Contents Successfully" to Pair("Tamam content kamyabi se load ho gaya", "تمام مواد کامیابی سے لوڈ ہو گیا"),
        "Refresh successfully" to Pair("Refresh kamyab ho gaya", "ریفریش کامیاب ہو گیا"),
        "Refresh & Sync completed" to Pair("Refresh aur Sync kamyab ho gaya", "ریفریش اور سنک مکمل ہو گیا"),
        "Data is up to date" to Pair("Data bilkul update hai", "ڈیٹا بالکل اپ ڈیٹ ہے"),
        "Sync failed. Please retry." to Pair("Sync nakam ho gaya. Dobara koshish karein.", "سنک ناکام ہو گیا۔ دوبارہ کوشش کریں۔"),
        "You are currently offline" to Pair("Aap offline hain", "آپ آف لائن ہیں"),
        "Account has been deactivated." to Pair("Account deactivate ho chuka hai.", "اکاؤنٹ غیر فعال کر دیا گیا ہے۔"),
        "content updated" to Pair("content update huwa", "مواد اپ ڈیٹ ہوا"),
        "Extraction Error" to Pair("Link Nikalney Mein Masla", "لنک نکالنے میں خرابی"),
        "Error in extracting links, please try again" to Pair("Link nikalne mein masla hua, dobara koshish karein.", "لنک نکالنے میں غلطی ہوئی، براہ کرم دوبارہ کوشش کریں"),
        "Your session has expired or needs verification. Please sign in again to continue syncing." to Pair("Aap ka session khatam ho gaya hai ya tasdeeq zaroori hai. Sync jari rakhne ke liye dobara sign in karein.", "آپ کا سیشن ختم ہو گیا ہے یا تصدیق درکار ہے۔ سنک جاری رکھنے کے لیے دوبارہ سائن ان کریں۔")
    )
}
