package com.moviznow.app.data.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.google.firebase.firestore.FieldValue
import com.moviznow.app.data.model.AndroidDeviceInfo
import com.moviznow.app.data.model.UserDeviceMap
import com.moviznow.app.data.model.WebDeviceInfo
import java.util.Locale
import kotlin.math.roundToInt

object DeviceInfoUtils {

    private fun cleanStr(raw: Any?, fallback: String = ""): String {
        val s = raw?.toString()?.trim().orEmpty()
        return if (s.isBlank() || s.equals("null", ignoreCase = true) || s.equals("undefined", ignoreCase = true)) {
            fallback
        } else {
            s
        }
    }

    private fun formatRamTier(totalBytes: Long): String {
        if (totalBytes <= 0L) return "Unknown"
        val gb = totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        val tier = when {
            gb < 0.8 -> return "${(totalBytes / (1024L * 1024L)).coerceAtLeast(1L)} MB"
            gb <= 1.2 -> "1 GB"
            gb <= 1.7 -> "1.5 GB"
            gb <= 2.3 -> "2 GB"
            gb <= 3.3 -> "3 GB"
            gb <= 4.4 -> "4 GB"
            gb <= 6.4 -> "6 GB"
            gb <= 8.6 -> "8 GB"
            gb <= 12.8 -> "12 GB"
            gb <= 16.8 -> "16 GB"
            gb <= 24.8 -> "24 GB"
            else -> "${gb.roundToInt()} GB"
        }
        return tier
    }

    private fun formatRomTier(totalBytes: Long): String {
        if (totalBytes <= 0L) return "Unknown"
        // Android internal storage partitions reserve OS/system space; align to commercial ROM tiers
        val gb = totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb <= 9.0 -> "8 GB"
            gb <= 18.0 -> "16 GB"
            gb <= 36.0 -> "32 GB"
            gb <= 70.0 -> "64 GB"
            gb <= 140.0 -> "128 GB"
            gb <= 270.0 -> "256 GB"
            gb <= 540.0 -> "512 GB"
            gb <= 1080.0 -> "1 TB"
            else -> "${gb.roundToInt()} GB"
        }
    }

    fun getAndroidDeviceInfo(context: Context): AndroidDeviceInfo {
        val androidVersion = cleanStr(Build.VERSION.RELEASE, "Unknown")
        val model = cleanStr(Build.MODEL, "Unknown")
        val manufacturer = cleanStr(Build.MANUFACTURER)

        var resolvedName = ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            try {
                resolvedName = cleanStr(
                    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
                )
            } catch (_: Exception) {
            }
        }
        if (resolvedName.isBlank()) {
            val brandCap = manufacturer.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
            }
            resolvedName = when {
                manufacturer.isNotBlank() && model.startsWith(manufacturer, ignoreCase = true) -> model
                brandCap.isNotBlank() && model != "Unknown" -> "$brandCap $model"
                else -> model
            }
        }

        val ram = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                formatRamTier(mi.totalMem)
            } else {
                "Unknown"
            }
        } catch (_: Exception) {
            "Unknown"
        }

        val rom = try {
            val stat = StatFs(Environment.getDataDirectory().path)
            formatRomTier(stat.totalBytes)
        } catch (_: Exception) {
            "Unknown"
        }

        return AndroidDeviceInfo(
            androidVersion = androidVersion,
            deviceName = resolvedName.ifBlank { model },
            model = model,
            osName = "Android",
            ram = ram,
            rom = rom
        )
    }

    fun toAndroidMap(info: AndroidDeviceInfo): Map<String, Any> = linkedMapOf(
        "androidVersion" to cleanStr(info.androidVersion, "Unknown"),
        "deviceName" to cleanStr(info.deviceName, "Unknown"),
        "model" to cleanStr(info.model, "Unknown"),
        "osName" to cleanStr(info.osName, "Android"),
        "ram" to cleanStr(info.ram, "Unknown"),
        "rom" to cleanStr(info.rom, "Unknown")
    )

    fun toWebMap(info: WebDeviceInfo): Map<String, Any> = linkedMapOf(
        "osVersion" to cleanStr(info.osVersion, "Unknown"),
        "deviceName" to cleanStr(info.deviceName, "Unknown"),
        "model" to cleanStr(info.model, "Unknown"),
        "osName" to cleanStr(info.osName, "Unknown"),
        "osType" to cleanStr(info.osType, "desktop"),
        "ram" to cleanStr(info.ram, "Unknown"),
        "rom" to cleanStr(info.rom, "Unknown")
    )

    fun parseDeviceMap(raw: Any?): UserDeviceMap? {
        val map = raw as? Map<*, *> ?: return null
        val webRaw = map["web"] as? Map<*, *>
        val androidRaw = map["android"] as? Map<*, *>

        val webInfo = webRaw?.let {
            val info = WebDeviceInfo(
                osVersion = cleanStr(it["osVersion"], "Unknown"),
                deviceName = cleanStr(it["deviceName"], "Unknown"),
                model = cleanStr(it["model"], "Unknown"),
                osName = cleanStr(it["osName"], "Unknown"),
                osType = cleanStr(it["osType"], "desktop"),
                ram = cleanStr(it["ram"], "Unknown"),
                rom = cleanStr(it["rom"], "Unknown")
            )
            val hasAny = info.osVersion != "Unknown" ||
                info.deviceName != "Unknown" ||
                info.model != "Unknown" ||
                info.osName != "Unknown" ||
                info.ram != "Unknown" ||
                info.rom != "Unknown"
            if (hasAny) info else null
        }

        val androidInfo = androidRaw?.let {
            val info = AndroidDeviceInfo(
                androidVersion = cleanStr(it["androidVersion"], "Unknown"),
                deviceName = cleanStr(it["deviceName"], "Unknown"),
                model = cleanStr(it["model"], "Unknown"),
                osName = cleanStr(it["osName"], "Android"),
                ram = cleanStr(it["ram"], "Unknown"),
                rom = cleanStr(it["rom"], "Unknown")
            )
            val hasAny = info.androidVersion != "Unknown" ||
                info.deviceName != "Unknown" ||
                info.model != "Unknown" ||
                info.ram != "Unknown" ||
                info.rom != "Unknown"
            if (hasAny) info else null
        }

        val legOs = cleanStr(map["os"]).ifBlank { null }
        val legModel = cleanStr(map["model"]).ifBlank { null }
        val legType = cleanStr(map["type"]).ifBlank { null }

        if (webInfo == null && androidInfo == null && legOs == null && legModel == null && legType == null) {
            return null
        }
        return UserDeviceMap(
            web = webInfo,
            android = androidInfo,
            os = legOs,
            model = legModel,
            type = legType
        )
    }

    fun hasLegacyFlatDeviceKeys(serverDeviceRaw: Any?): Boolean {
        val map = serverDeviceRaw as? Map<*, *> ?: return false
        return cleanStr(map["os"]).isNotBlank() ||
            cleanStr(map["model"]).isNotBlank() ||
            cleanStr(map["type"]).isNotBlank()
    }

    fun hasAndroidDeviceChanged(serverDeviceRaw: Any?, current: AndroidDeviceInfo): Boolean {
        val map = serverDeviceRaw as? Map<*, *> ?: return true
        val existingAndroid = map["android"] as? Map<*, *> ?: return true
        val parsedExisting = AndroidDeviceInfo(
            androidVersion = cleanStr(existingAndroid["androidVersion"], "Unknown"),
            deviceName = cleanStr(existingAndroid["deviceName"], "Unknown"),
            model = cleanStr(existingAndroid["model"], "Unknown"),
            osName = cleanStr(existingAndroid["osName"], "Android"),
            ram = cleanStr(existingAndroid["ram"], "Unknown"),
            rom = cleanStr(existingAndroid["rom"], "Unknown")
        )
        return parsedExisting != current
    }

    /**
     * Builds the Firestore delta map for `device` (`{ android: {...}, ... }`),
     * optionally adding FieldValue.delete() for legacy flat `os`/`model`/`type` keys
     * while never touching `device.web`.
     */
    fun buildAndroidDeviceFirestorePayload(
        serverDeviceRaw: Any?,
        current: AndroidDeviceInfo
    ): MutableMap<String, Any> {
        val payload = linkedMapOf<String, Any>(
            "android" to toAndroidMap(current)
        )
        if (hasLegacyFlatDeviceKeys(serverDeviceRaw)) {
            payload["os"] = FieldValue.delete()
            payload["model"] = FieldValue.delete()
            payload["type"] = FieldValue.delete()
        }
        return payload
    }

    /**
     * Builds a clean JS/Firestore-free map combining existing `device.web` with updated `device.android`
     * for local cache / profile reconstruction.
     */
    fun mergeDeviceRawWithAndroid(
        existingDeviceRaw: Any?,
        current: AndroidDeviceInfo
    ): Map<String, Any> {
        val out = linkedMapOf<String, Any>()
        val existingMap = existingDeviceRaw as? Map<*, *>
        val webRaw = existingMap?.get("web") as? Map<*, *>
        if (webRaw != null) {
            val cleanWeb = linkedMapOf<String, Any>()
            webRaw.forEach { (k, v) ->
                if (k != null && v != null && v !is FieldValue) {
                    cleanWeb[k.toString()] = v
                }
            }
            if (cleanWeb.isNotEmpty()) {
                out["web"] = cleanWeb
            }
        }
        out["android"] = toAndroidMap(current)
        return out
    }

    /**
     * Combines `device` objects from multiple user docs during account merge, preserving both `web` and `android`.
     */
    fun mergeDeviceRawList(rawList: List<Any?>, currentAndroid: AndroidDeviceInfo): Map<String, Any> {
        val out = linkedMapOf<String, Any>()
        var foundWeb: Map<String, Any>? = null
        for (raw in rawList) {
            val parsed = parseDeviceMap(raw)
            if (foundWeb == null && parsed?.web != null) {
                foundWeb = toWebMap(parsed.web)
            }
        }
        if (foundWeb != null) {
            out["web"] = foundWeb
        }
        out["android"] = toAndroidMap(currentAndroid)
        return out
    }
}
