package com.kmnexus.quotameter.core.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import com.kmnexus.quotameter.domain.settings.LanguagePreference
import java.util.Locale

object AppLocaleController {
    @Volatile
    private var legacyLanguagePreference: LanguagePreference = LanguagePreference.System

    @Volatile
    private var lastObservedLocaleTags: String? = null

    @Volatile
    private var legacyLocaleAppliedListener: (() -> Unit)? = null

    private val vietnameseLocale: Locale = Locale.forLanguageTag("vi")

    fun registerLegacyLocaleAppliedListener(listener: (() -> Unit)?) {
        legacyLocaleAppliedListener = listener
    }

    fun currentPlatformLanguagePreference(context: Context): LanguagePreference? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return null
        }
        val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
        return if (locales == null || locales.isEmpty) {
            LanguagePreference.System
        } else {
            LanguagePreference.fromLocaleTag(locales[0]?.toLanguageTag())
        }
    }

    fun resolveEffectiveLanguagePreference(
        context: Context,
        storedPreference: LanguagePreference,
    ): LanguagePreference = currentPlatformLanguagePreference(context) ?: storedPreference

    fun applyStartupLocale(
        context: Context,
        storedPreference: LanguagePreference = LanguagePreference.System,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val platformPreference = currentPlatformLanguagePreference(context) ?: LanguagePreference.System
            if (platformPreference == LanguagePreference.System) {
                updateProcessResources(context, supportedSystemLocaleList())
            } else {
                platformPreference.localeTag
                    ?.let(LocaleList::forLanguageTags)
                    ?.get(0)
                    ?.let(Locale::setDefault)
            }
            lastObservedLocaleTags = context.resources.configuration.locales.toLanguageTags()
            return
        }
        legacyLanguagePreference = storedPreference
        val targetLocales = storedPreference.localeTag?.let(LocaleList::forLanguageTags)
            ?: supportedSystemLocaleList()
        updateProcessResources(context, targetLocales)
        lastObservedLocaleTags = targetLocales.toLanguageTags()
    }

    fun applyLanguage(context: Context, preference: LanguagePreference) {
        val targetLocales = preference.localeTag?.let(LocaleList::forLanguageTags)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            val platformLocales = targetLocales ?: LocaleList.getEmptyLocaleList()
            if (localeManager != null &&
                localeManager.applicationLocales.toLanguageTags() != platformLocales.toLanguageTags()
            ) {
                localeManager.applicationLocales = platformLocales
            }
            if (preference == LanguagePreference.System) {
                updateProcessResources(context.applicationContext, supportedSystemLocaleList())
            }
            return
        }
        val previous = legacyLanguagePreference
        legacyLanguagePreference = preference
        val resolvedLocales = targetLocales ?: supportedSystemLocaleList()
        updateProcessResources(context.applicationContext, resolvedLocales)
        lastObservedLocaleTags = resolvedLocales.toLanguageTags()
        if (previous != preference) {
            legacyLocaleAppliedListener?.invoke()
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>()
                .firstOrNull()
                ?.recreate()
        }
    }

    fun wrapContextForLegacyApi(base: Context): Context =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            base
        } else {
            localizedContext(base, legacyLanguagePreference)
        }

    fun onConfigurationChanged(context: Context, newConfig: Configuration): Boolean {
        val effectiveLocales = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (currentPlatformLanguagePreference(context) == LanguagePreference.System) {
                val resolved = supportedSystemLocaleList(newConfig.locales)
                resolved[0]?.let(Locale::setDefault)
                if (context.resources.configuration.locales.toLanguageTags() != resolved.toLanguageTags()) {
                    updateProcessResources(context, resolved)
                }
                resolved
            } else {
                newConfig.locales[0]?.let(Locale::setDefault)
                newConfig.locales
            }
        } else {
            val resolved = legacyLanguagePreference.localeTag?.let(LocaleList::forLanguageTags)
                ?: supportedSystemLocaleList(newConfig.locales)
            updateProcessResources(context, resolved)
            resolved
        }
        val effectiveTags = effectiveLocales.toLanguageTags()
        val changed = lastObservedLocaleTags != effectiveTags
        lastObservedLocaleTags = effectiveTags
        return changed
    }

    fun localizedContext(context: Context, preference: LanguagePreference): Context {
        val localeList = preference.localeTag?.let(LocaleList::forLanguageTags) ?: supportedSystemLocaleList()
        return context.createConfigurationContext(
            Configuration(context.resources.configuration).apply {
                setLocales(localeList)
            },
        )
    }

    internal fun supportedSystemLocaleList(
        systemLocales: LocaleList = Resources.getSystem().configuration.locales,
    ): LocaleList {
        for (index in 0 until systemLocales.size()) {
            val locale = systemLocales[index]
            val supportedLocale = when (locale.language.lowercase(Locale.ROOT)) {
                "en" -> Locale.ENGLISH
                "vi" -> vietnameseLocale
                "zh" -> if (
                    locale.country.equals("CN", ignoreCase = true) ||
                    locale.script.equals("Hans", ignoreCase = true)
                ) {
                    Locale.SIMPLIFIED_CHINESE
                } else {
                    null
                }
                else -> null
            }
            if (supportedLocale != null) {
                return LocaleList(supportedLocale)
            }
        }
        return LocaleList(Locale.ENGLISH)
    }

    @Suppress("DEPRECATION")
    private fun updateProcessResources(context: Context, localeList: LocaleList) {
        val primaryLocale = localeList[0] ?: return
        Locale.setDefault(primaryLocale)
        context.resources.updateConfiguration(
            Configuration(context.resources.configuration).apply {
                setLocales(localeList)
            },
            context.resources.displayMetrics,
        )
    }
}
