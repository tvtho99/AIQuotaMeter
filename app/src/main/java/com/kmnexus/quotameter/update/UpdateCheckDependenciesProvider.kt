package com.kmnexus.quotameter.update

import com.kmnexus.quotameter.domain.update.AppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateNotifier
import com.kmnexus.quotameter.domain.update.UpdatePreferenceStore

interface UpdateCheckDependenciesProvider {
    val appUpdateCheck: AppUpdateCheckUseCase
    val updatePreferenceStore: UpdatePreferenceStore
    val appUpdateNotifier: AppUpdateNotifier
    val currentVersionName: String
}
