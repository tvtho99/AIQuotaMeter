package com.kmnexus.quotameter.domain.settings

import java.util.Locale

enum class LanguagePreference(val storageName: String, val localeTag: String?) {
    System("system", null),
    SimplifiedChinese("zh_hans", "zh-CN"),
    English("en", "en"),
    Vietnamese("vi", "vi"),
    ;

    companion object {
        fun fromStorage(value: String?): LanguagePreference =
            entries.firstOrNull { it.storageName == value } ?: System

        fun fromLocaleTag(tag: String?): LanguagePreference {
            val trimmed = tag?.trim()?.takeIf { it.isNotEmpty() } ?: return System
            val locale = Locale.forLanguageTag(trimmed)
            return when (locale.language.lowercase(Locale.ROOT)) {
                "en" -> English
                "vi" -> Vietnamese
                "zh" -> {
                    val isSimplified = locale.country.equals("CN", ignoreCase = true) ||
                        locale.script.equals("Hans", ignoreCase = true)
                    if (isSimplified) SimplifiedChinese else System
                }
                else -> System
            }
        }
    }
}
