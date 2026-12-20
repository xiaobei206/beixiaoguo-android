package com.beixiaoguo.mobile.cast

import android.os.Build
import java.util.Locale

/** Human-readable relay names without changing a receiver's stable ID or short code. */
internal object RelayDeviceNames {
    private val modelNames = mapOf(
        "22041211AC" to "Redmi K50", "22011211C" to "Redmi K50 Pro",
        "21121210C" to "Redmi K50 Gaming", "22081212C" to "Redmi K50 Ultra",
        "23013RK75C" to "Redmi K60", "22127RK46C" to "Redmi K60 Pro",
        "22122RK93C" to "Redmi K60E", "23078RKD5C" to "Redmi K60 Ultra",
        "23113RKC6C" to "Redmi K70", "23117RK66C" to "Redmi K70 Pro",
        "2311DRK48C" to "Redmi K70E", "2407FRK8EC" to "Redmi K70 Ultra",
        "24117RK2CC" to "REDMI K80", "24122RKC7C" to "REDMI K80 Pro",
        "24127RK2CC" to "REDMI K80 Pro ALSC", "25060RK16C" to "REDMI K80 Ultra",
        "2510DRK44C" to "REDMI K90", "25102RKBEC" to "REDMI K90 Pro Max",
        "25102RK69C" to "REDMI K90 Pro Max ALSC", "2604FRK1EC" to "REDMI K90 Max",
        "IPHONE12,1" to "iPhone 11",
        "IPHONE12,3" to "iPhone 11 Pro",
        "IPHONE12,5" to "iPhone 11 Pro Max",
        "IPHONE13,1" to "iPhone 12 mini",
        "IPHONE13,2" to "iPhone 12",
        "IPHONE13,3" to "iPhone 12 Pro",
        "IPHONE13,4" to "iPhone 12 Pro Max",
        "IPHONE14,4" to "iPhone 13 mini",
        "IPHONE14,5" to "iPhone 13",
        "IPHONE14,2" to "iPhone 13 Pro",
        "IPHONE14,3" to "iPhone 13 Pro Max",
        "IPHONE14,7" to "iPhone 14",
        "IPHONE14,8" to "iPhone 14 Plus",
        "IPHONE15,2" to "iPhone 14 Pro",
        "IPHONE15,3" to "iPhone 14 Pro Max",
        "IPHONE15,4" to "iPhone 15",
        "IPHONE15,5" to "iPhone 15 Plus",
        "IPHONE16,1" to "iPhone 15 Pro",
        "IPHONE16,2" to "iPhone 15 Pro Max",
        "IPHONE17,3" to "iPhone 16",
        "IPHONE17,4" to "iPhone 16 Plus",
        "IPHONE17,1" to "iPhone 16 Pro",
        "IPHONE17,2" to "iPhone 16 Pro Max",
        "IPHONE17,5" to "iPhone 16e",
        "IPHONE18,3" to "iPhone 17",
        "IPHONE18,4" to "iPhone 17 Air",
        "IPHONE18,1" to "iPhone 17 Pro",
        "IPHONE18,2" to "iPhone 17 Pro Max",
    )

    fun currentPhoneModel(): String {
        val buildModel = Build.MODEL.orEmpty().trim()
        val propertyModel = systemProperty("ro.product.model").ifBlank { buildModel }
        val mapped = readableModelName(buildModel) ?: readableModelName(propertyModel)
        val marketName = systemProperty("ro.product.marketname")
        return when {
            mapped?.contains("ALSC", ignoreCase = true) == true -> mapped
            marketName.isNotBlank() -> marketName
            mapped != null -> mapped
            propertyModel.isNotBlank() -> propertyModel.removePrefix("Xiaomi ").trim()
            else -> "Android 手机"
        }
    }

    fun readableModelName(value: String): String? {
        val normalized = value.trim().uppercase(Locale.ROOT)
        return modelNames[normalized] ?: modelNames[normalized.substringAfterLast(' ').trim()]
    }

    fun discoveredDisplayName(label: String, manufacturer: String, model: String, isPhone: Boolean, serviceName: String): String {
        if (!isPhone) return label.trim().ifBlank { serviceName }
        val cleanLabel = label.trim()
        val generic = setOf("", "开心果 Android", "贝小果 Android", "贝小果 iOS", "贝小果 iOS 16.1", "iPhone/iPad", "Android 手机")
        if (cleanLabel !in generic) return cleanLabel
        return readableModelName(model)
            ?: model.trim().takeIf { it.isNotBlank() && it !in generic }
            ?: cleanLabel.takeIf { it.isNotBlank() }
            ?: manufacturer.trim().takeIf { it.isNotBlank() }?.let { "$it 手机" }
            ?: "手机"
    }

    fun detail(displayName: String, manufacturer: String, model: String, shortCode: String, isPhone: Boolean): String {
        val code = shortCode.trim().takeIf { it.isNotEmpty() }?.let { "编号 $it" }
        if (isPhone) return code.orEmpty()
        return listOf(
            manufacturer.trim().takeIf { it.isNotEmpty() },
            model.trim().takeIf { it.isNotEmpty() && !it.equals(displayName, ignoreCase = true) },
            code,
        ).filterNotNull().joinToString(" · ")
    }

    private fun systemProperty(key: String): String = runCatching {
        val properties = Class.forName("android.os.SystemProperties")
        val get = properties.getDeclaredMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String).orEmpty().trim()
    }.getOrDefault("")
}
