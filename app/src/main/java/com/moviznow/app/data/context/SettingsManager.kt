package com.moviznow.app.data.context

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BankAccount(
    val id: String = "",
    val name: String = "",
    val accountNumber: String = "",
    val accountTitle: String = "",
    val color: String = "#00c652",
    val labelColor: String = "#00c652",
    val textColor: String = "#ffffff",
    val iconUrl: String = ""
)

data class AppSettings(
    val headerText: String = "MovizNow",
    val scrollingText: String = "",
    val membershipFee: Int = 200,
    val movieFee: Int = 50,
    val seasonFee: Int = 100,
    val paymentDetails: String = "",
    val itemsPerPage: Int = 20,
    val recentViewLimit: Int = 10,
    val recommendedLimit: Int = 10,
    val defaultAppImage: String = "https://picsum.photos/seed/movie/400/600",
    val supportNumber: String = "3416286423",
    val accountTitle: String = "Asmat Ullah",
    val accountNumber: String = "03416286423",
    val isTrialEnabled: Boolean = true,
    val isPhoneLoginEnabled: Boolean = true,
    val isAdminContactEnabled: Boolean = true,
    val isPaymentEnabled: Boolean = true,
    val bankAccounts: List<BankAccount> = listOf(
        BankAccount(
            id = "3",
            name = "NayaPay",
            accountNumber = "",
            accountTitle = "",
            color = "#ff6b00",
            labelColor = "#ffffff",
            textColor = "#e66b00",
            iconUrl = "https://vectorseek.com/wp-content/uploads/2025/07/Nayapay-icon-New-Logo-PNG-SVG-Logo-01.png"
        ),
        BankAccount(
            id = "4",
            name = "Raast",
            accountNumber = "PK93NAYA1234503416286423",
            accountTitle = "",
            color = "#00e6b8",
            labelColor = "#ffffff",
            textColor = "#197300",
            iconUrl = "https://encrypted-tbn0.gstatic.com/images?q=tbn:ANd9GcQuqtHd4ShORHxOyrbXLI8bMVwjm3Cy8y7PSw&s"
        ),
        BankAccount(
            id = "1776354130666",
            name = "Easypaisa",
            accountNumber = "",
            accountTitle = "",
            color = "#3b82f6",
            labelColor = "#ffffff",
            textColor = "#028500",
            iconUrl = "https://encrypted-tbn0.gstatic.com/images?q=tbn:ANd9GcSi9tFNvv8pCABFwyVCbBZh58j_X-19NR6tHagHA-aJPQ&s=10"
        ),
        BankAccount(
            id = "1776354131250",
            name = "Jazzcash",
            accountNumber = "",
            accountTitle = "",
            color = "#3b82f6",
            labelColor = "#ffffff",
            textColor = "#ff0000",
            iconUrl = "https://encrypted-tbn0.gstatic.com/images?q=tbn:ANd9GcSOH4d35QnlwVb9kfU5flVG-_SbLuxTW535OmZ52ziFIw&s=10"
        )
    ),
    val whatsappChannelLink: String = "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n",
    val whatsappClipsLink: String = "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ",
    val isMaintenanceModeEnabled: Boolean = false,
    val maintenanceMessage: String = "",
    val maintenanceEndTime: String = "",
    val githubToken: String = ""
)

class SettingsManager(private val context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("moviznow_settings_prefs", Context.MODE_PRIVATE)
    private val safeStorage = com.moviznow.app.data.util.SafeStorage.getInstance(context)

    private val scope = CoroutineScope(Dispatchers.IO)
    private val _settings = MutableStateFlow(loadCachedSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    @Volatile
    var lastException: Exception? = null
        private set

    init {
        // Instant load from disk cache with zero direct Firestore startup connection
        val cached = loadCachedSettings()
        _settings.value = cached
        com.moviznow.app.data.util.ContentFormatters.activeSupportNumber =
            com.moviznow.app.data.util.ContentFormatters.formatContactNumber(cached.supportNumber)
    }

    private fun loadCachedSettings(): AppSettings {
        val raw = prefs.getString("cached_app_settings", null)
            ?: safeStorage.getItem("cached_app_settings")
        if (raw.isNullOrBlank()) return AppSettings()
        return try {
            val json = JSONObject(raw)
            if (json.optInt("schemaVersion", 0) < 2) return AppSettings()
            parseSettingsJson(json)
        } catch (_: Exception) {
            AppSettings()
        }
    }

    fun getCachedSettingsVersion(): String {
        val fromPrefs = prefs.getString("cached_settings_version", null)?.trim().orEmpty()
        if (fromPrefs.isNotEmpty()) return fromPrefs
        return safeStorage.getCachedSettingsVersion()?.toString()?.trim().orEmpty()
    }

    fun hasCachedPublicSettings(): Boolean = hasSyncedScrollingText()

    fun applyRemotePublicSettingsJson(json: JSONObject, version: String): Boolean {
        return try {
            val parsed = parseSettingsJson(json)
            var supNum = parsed.supportNumber
            if (supNum == "3363284466" || supNum == "03363284466") {
                supNum = "3416286423"
            }
            val merged = parsed.copy(
                supportNumber = supNum,
                bankAccounts = if (json.has("bankAccounts") && (json.optJSONArray("bankAccounts")?.length() ?: 0) > 0) {
                    parsed.bankAccounts
                } else {
                    _settings.value.bankAccounts
                },
                githubToken = parsed.githubToken.ifBlank { _settings.value.githubToken }
            )
            com.moviznow.app.data.util.ContentFormatters.activeSupportNumber =
                com.moviznow.app.data.util.ContentFormatters.formatContactNumber(merged.supportNumber)
            _settings.value = merged
            saveSettingsToPrefs(merged)
            val cleanVer = version.trim()
            if (cleanVer.isNotEmpty()) {
                prefs.edit().putString("cached_settings_version", cleanVer).apply()
                safeStorage.setCachedSettingsVersion(cleanVer)
            }
            true
        } catch (e: Exception) {
            lastException = e
            false
        }
    }

    /**
     * Checks whether the local cache exists and already includes the `scrollingText` field and schemaVersion >= 2.
     * Ensures stale caches from earlier app builds automatically fetch the latest settings.
     */
    fun hasSyncedScrollingText(): Boolean {
        val raw = prefs.getString("cached_app_settings", null)
            ?: safeStorage.getItem("cached_app_settings")
            ?: return false
        return try {
            val json = JSONObject(raw)
            json.has("scrollingText") && json.optInt("schemaVersion", 0) >= 2
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Refreshes settings only when explicitly forced or missing local cache.
     * Controlled primarily by RefreshAppDataManager checking chunk_meta.
     */
    fun refreshSettings(force: Boolean = false) {
        if (!force && hasSyncedScrollingText()) {
            return
        }
        scope.launch {
            fetchAndApplyRemoteSettings()
        }
    }

    suspend fun fetchAndApplyRemoteSettings(): Boolean = withContext(Dispatchers.IO) {
        lastException = null
        try {
            _isLoading.value = true
            val firestore = try {
                FirebaseFirestore.getInstance(FirebaseApp.getInstance(), "moviznow-app")
            } catch (_: Exception) {
                FirebaseFirestore.getInstance()
            }

            val doc = firestore.collection("settings").document("app_settings").get().await()
            if (doc.exists()) {
                val data = doc.data ?: emptyMap()
                val accountsList = mutableListOf<BankAccount>()
                val rawBankArr = data["bankAccounts"] as? List<*>
                rawBankArr?.forEach { item ->
                    if (item is Map<*, *>) {
                        accountsList.add(
                            BankAccount(
                                id = item["id"]?.toString().orEmpty(),
                                name = item["name"]?.toString().orEmpty(),
                                accountNumber = item["accountNumber"]?.toString().orEmpty(),
                                accountTitle = item["accountTitle"]?.toString().orEmpty(),
                                color = item["color"]?.toString().orEmpty().ifBlank { "#10b981" },
                                labelColor = item["labelColor"]?.toString().orEmpty(),
                                textColor = item["textColor"]?.toString().orEmpty(),
                                iconUrl = item["iconUrl"]?.toString().orEmpty()
                            )
                        )
                    }
                }

                var supNum = (data["supportNumber"] as? String) ?: "3416286423"
                if (supNum == "3363284466" || supNum == "03363284466") {
                    supNum = "3416286423"
                }

                val remoteScrollingText = ((data["scrollingText"] as? String)
                    ?: (data["scrollingBanner"] as? String)
                    ?: (data["bannerText"] as? String))
                    ?.trim()
                    .orEmpty()

                val updated = AppSettings(
                    headerText = (data["headerText"] as? String) ?: "MovizNow",
                    scrollingText = remoteScrollingText,
                    membershipFee = (data["membershipFee"] as? Number)?.toInt() ?: 200,
                    movieFee = (data["movieFee"] as? Number)?.toInt() ?: 50,
                    seasonFee = (data["seasonFee"] as? Number)?.toInt() ?: 100,
                    paymentDetails = (data["paymentDetails"] as? String).orEmpty(),
                    itemsPerPage = (data["itemsPerPage"] as? Number)?.toInt() ?: 20,
                    recentViewLimit = (data["recentViewLimit"] as? Number)?.toInt() ?: 10,
                    recommendedLimit = (data["recommendedLimit"] as? Number)?.toInt() ?: 10,
                    defaultAppImage = (data["defaultAppImage"] as? String)?.takeIf { it.isNotBlank() }
                        ?: "https://picsum.photos/seed/movie/400/600",
                    supportNumber = supNum,
                    accountTitle = (data["accountTitle"] as? String) ?: "Asmat Ullah",
                    accountNumber = (data["accountNumber"] as? String) ?: "03416286423",
                    isTrialEnabled = (data["isTrialEnabled"] as? Boolean) ?: true,
                    isPhoneLoginEnabled = (data["isPhoneLoginEnabled"] as? Boolean) ?: true,
                    isAdminContactEnabled = (data["isAdminContactEnabled"] as? Boolean) ?: true,
                    isPaymentEnabled = (data["isPaymentEnabled"] as? Boolean) ?: true,
                    bankAccounts = if (accountsList.isNotEmpty()) accountsList else _settings.value.bankAccounts,
                    whatsappChannelLink = (data["whatsappChannelLink"] as? String)?.takeIf { it.isNotBlank() }
                        ?: "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n",
                    whatsappClipsLink = (data["whatsappClipsLink"] as? String)?.takeIf { it.isNotBlank() }
                        ?: "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ",
                    isMaintenanceModeEnabled = (data["isMaintenanceModeEnabled"] as? Boolean) ?: false,
                    maintenanceMessage = (data["maintenanceMessage"] as? String).orEmpty(),
                    maintenanceEndTime = (data["maintenanceEndTime"] as? String).orEmpty(),
                    githubToken = (data["githubToken"] as? String).orEmpty()
                )

                com.moviznow.app.data.util.ContentFormatters.activeSupportNumber =
                    com.moviznow.app.data.util.ContentFormatters.formatContactNumber(updated.supportNumber)
                _settings.value = updated
                saveSettingsToPrefs(updated)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            lastException = e
            false
        } finally {
            _isLoading.value = false
        }
    }

    private fun parseSettingsJson(json: JSONObject): AppSettings {
        val accounts = mutableListOf<BankAccount>()
        val arr = json.optJSONArray("bankAccounts")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val b = arr.getJSONObject(i)
                accounts.add(
                    BankAccount(
                        id = b.optString("id"),
                        name = b.optString("name"),
                        accountNumber = b.optString("accountNumber"),
                        accountTitle = b.optString("accountTitle"),
                        color = b.optString("color", "#10b981"),
                        labelColor = b.optString("labelColor", ""),
                        textColor = b.optString("textColor", ""),
                        iconUrl = b.optString("iconUrl")
                    )
                )
            }
        }

        return AppSettings(
            headerText = json.optString("headerText", "MovizNow"),
            scrollingText = json.optString("scrollingText", ""),
            membershipFee = json.optInt("membershipFee", 200),
            movieFee = json.optInt("movieFee", 50),
            seasonFee = json.optInt("seasonFee", 100),
            paymentDetails = json.optString("paymentDetails", ""),
            itemsPerPage = json.optInt("itemsPerPage", 20),
            recentViewLimit = json.optInt("recentViewLimit", 10),
            recommendedLimit = json.optInt("recommendedLimit", 10),
            defaultAppImage = json.optString("defaultAppImage", "https://picsum.photos/seed/movie/400/600"),
            supportNumber = json.optString("supportNumber", "3416286423"),
            accountTitle = json.optString("accountTitle", "Asmat Ullah"),
            accountNumber = json.optString("accountNumber", "03416286423"),
            isTrialEnabled = json.optBoolean("isTrialEnabled", true),
            isPhoneLoginEnabled = json.optBoolean("isPhoneLoginEnabled", true),
            isAdminContactEnabled = json.optBoolean("isAdminContactEnabled", true),
            isPaymentEnabled = json.optBoolean("isPaymentEnabled", true),
            bankAccounts = if (accounts.isNotEmpty()) accounts else AppSettings().bankAccounts,
            whatsappChannelLink = json.optString("whatsappChannelLink", "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n"),
            whatsappClipsLink = json.optString("whatsappClipsLink", "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ"),
            isMaintenanceModeEnabled = json.optBoolean("isMaintenanceModeEnabled", false),
            maintenanceMessage = json.optString("maintenanceMessage", ""),
            maintenanceEndTime = json.optString("maintenanceEndTime", ""),
            githubToken = json.optString("githubToken", "")
        )
    }

    private fun saveSettingsToPrefs(s: AppSettings) {
        try {
            val json = JSONObject().apply {
                put("schemaVersion", 2)
                put("headerText", s.headerText)
                put("scrollingText", s.scrollingText)
                put("membershipFee", s.membershipFee)
                put("movieFee", s.movieFee)
                put("seasonFee", s.seasonFee)
                put("paymentDetails", s.paymentDetails)
                put("itemsPerPage", s.itemsPerPage)
                put("recentViewLimit", s.recentViewLimit)
                put("recommendedLimit", s.recommendedLimit)
                put("defaultAppImage", s.defaultAppImage)
                put("supportNumber", s.supportNumber)
                put("accountTitle", s.accountTitle)
                put("accountNumber", s.accountNumber)
                put("isTrialEnabled", s.isTrialEnabled)
                put("isPhoneLoginEnabled", s.isPhoneLoginEnabled)
                put("isAdminContactEnabled", s.isAdminContactEnabled)
                put("isPaymentEnabled", s.isPaymentEnabled)
                put("whatsappChannelLink", s.whatsappChannelLink)
                put("whatsappClipsLink", s.whatsappClipsLink)
                put("isMaintenanceModeEnabled", s.isMaintenanceModeEnabled)
                put("maintenanceMessage", s.maintenanceMessage)
                put("maintenanceEndTime", s.maintenanceEndTime)
                put("githubToken", s.githubToken)

                val bArr = JSONArray()
                s.bankAccounts.forEach { b ->
                    val bObj = JSONObject().apply {
                        put("id", b.id)
                        put("name", b.name)
                        put("accountNumber", b.accountNumber)
                        put("accountTitle", b.accountTitle)
                        put("color", b.color)
                        put("labelColor", b.labelColor)
                        put("textColor", b.textColor)
                        put("iconUrl", b.iconUrl)
                    }
                    bArr.put(bObj)
                }
                put("bankAccounts", bArr)
            }
            val jsonStr = json.toString()
            prefs.edit().putString("cached_app_settings", jsonStr).apply()
            safeStorage.setItem("cached_app_settings", jsonStr)
        } catch (_: Exception) {}
    }
}
