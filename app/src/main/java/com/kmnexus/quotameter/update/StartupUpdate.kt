package com.kmnexus.quotameter.update

import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.domain.update.AppUpdateCheckResult
import com.kmnexus.quotameter.domain.update.AppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import com.kmnexus.quotameter.domain.update.AppVersionComparator
import com.kmnexus.quotameter.domain.update.UpdatePreferenceStore

internal suspend fun startupUpdate(
    store: UpdatePreferenceStore,
    checker: AppUpdateCheckUseCase,
    version: String,
): AppUpdateInfo? {
    val prefs = suspendRunCatching { store.preferences() }.getOrNull()
    if (prefs?.autoCheckEnabled != true) return null
    val result = suspendRunCatching { checker.checkForUpdate(version) }.getOrNull()
    val available = when (result) {
        is AppUpdateCheckResult.UpdateAvailable -> result.update
        is AppUpdateCheckResult.Failure, null -> prefs.availableUpdate?.takeIf {
            AppVersionComparator.isRemoteVersionNewer(version, it.versionName)
        }
        else -> null
    }
    if (available != prefs.availableUpdate) suspendRunCatching { store.setAvailableUpdate(available) }
    return available
}
