package com.kmnexus.quotameter

import android.app.Application
import android.content.res.Configuration as AndroidConfiguration
import android.os.Build
import androidx.work.Configuration
import com.kmnexus.quotameter.BuildConfig
import com.kmnexus.quotameter.app.AppContainer
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.core.i18n.AppLocaleController
import com.kmnexus.quotameter.domain.account.AccountDeleteUseCase
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.account.AccountRenameUseCase
import com.kmnexus.quotameter.domain.account.DefaultAccountSelectUseCase
import com.kmnexus.quotameter.data.currency.ExchangeRateReader
import com.kmnexus.quotameter.domain.auth.SessionLoginUseCase
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceReader
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceStore
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginController
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginNotifier
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.settings.DEFAULT_REFRESH_INTERVAL_MINUTES
import com.kmnexus.quotameter.domain.settings.LanguagePreference
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceStore
import com.kmnexus.quotameter.domain.settings.PrimaryQuotaWindowPreferenceStore
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearUseCase
import com.kmnexus.quotameter.domain.settings.RetentionPreferenceStore
import com.kmnexus.quotameter.domain.theme.AppearancePreferenceStore
import com.kmnexus.quotameter.domain.theme.ThemeMode
import com.kmnexus.quotameter.domain.update.AppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateNotifier
import com.kmnexus.quotameter.domain.update.UpdatePreferenceStore
import com.kmnexus.quotameter.refresh.ExchangeRateRefresher
import com.kmnexus.quotameter.refresh.QuotaRefreshDependenciesProvider
import com.kmnexus.quotameter.refresh.RefreshCoordinator
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import com.kmnexus.quotameter.ui.home.HomeProviderQuotaStatesLoader
import com.kmnexus.quotameter.ui.home.HomeProviderRefreshUseCase
import com.kmnexus.quotameter.ui.home.HomeRefreshUseCase
import com.kmnexus.quotameter.ui.home.HomeTrendHistoryLoader
import com.kmnexus.quotameter.refresh.RefreshWorkScheduler
import com.kmnexus.quotameter.app.NotificationWindowChoicesLoader
import com.kmnexus.quotameter.ui.account.AccountQuotaAlertEvaluationRequester
import com.kmnexus.quotameter.ui.auth.CursorBrowserPoll
import com.kmnexus.quotameter.ui.settings.SettingsBackgroundRefreshStatusReader
import com.kmnexus.quotameter.ui.settings.SettingsDiagnosticsReader
import com.kmnexus.quotameter.update.UpdateCheckDependenciesProvider
import com.kmnexus.quotameter.update.UpdateCheckWorkScheduler
import com.kmnexus.quotameter.widget.WidgetQuotaStateLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class QuotaMeterApp :
    Application(),
    Configuration.Provider,
    QuotaRefreshDependenciesProvider,
    UpdateCheckDependenciesProvider {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val appContainer: AppContainer by lazy {
        AppContainer.create(this)
    }

    override val workManagerConfiguration: Configuration =
        Configuration.Builder().build()

    override val refreshCoordinator: RefreshCoordinator
        get() = appContainer.refreshCoordinator

    override val exchangeRateRefresher: ExchangeRateRefresher
        get() = appContainer.exchangeRateRefresher

    val accountListUseCase: AccountListUseCase
        get() = appContainer.accountListUseCase

    val accountDeleteUseCase: AccountDeleteUseCase
        get() = appContainer.accountDeleteUseCase

    val defaultAccountSelectUseCase: DefaultAccountSelectUseCase
        get() = appContainer.defaultAccountSelectUseCase

    val accountRenameUseCase: AccountRenameUseCase
        get() = appContainer.accountRenameUseCase

    val accountRefreshAllUseCase: com.kmnexus.quotameter.ui.account.AccountRefreshAllUseCase
        get() = appContainer.accountRefreshAllUseCase

    val accountQuotaAlertEvaluationRequester: AccountQuotaAlertEvaluationRequester
        get() = appContainer.accountQuotaAlertEvaluationRequester

    val homeCurrentQuotaStateLoader: HomeCurrentQuotaStateLoader
        get() = appContainer.homeCurrentQuotaStateLoader

    val homeRefreshUseCase: HomeRefreshUseCase
        get() = appContainer.homeRefreshUseCase

    val homeDisplayPreferenceStore: HomeDisplayPreferenceStore
        get() = appContainer.homeDisplayPreferenceStore

    val homeProviderQuotaStatesLoader: HomeProviderQuotaStatesLoader
        get() = appContainer.homeProviderQuotaStatesLoader

    val homeProviderRefreshUseCase: HomeProviderRefreshUseCase
        get() = appContainer.homeProviderRefreshUseCase

    val deviceCodeLoginController: DeviceCodeLoginController
        get() = appContainer.deviceCodeLoginController

    val deviceCodeLoginControllers: Map<ProviderId, DeviceCodeLoginController>
        get() = appContainer.deviceCodeLoginControllers

    val deviceCodeLoginNotifiers: Map<ProviderId, DeviceCodeLoginNotifier>
        get() = appContainer.deviceCodeLoginNotifiers

    val deviceCodeLoginNotifier: DeviceCodeLoginNotifier
        get() = appContainer.deviceCodeLoginNotifier

    val retentionPreferenceStore: RetentionPreferenceStore
        get() = appContainer.retentionPreferences

    val notificationPreferenceStore: NotificationPreferenceStore
        get() = appContainer.notificationPreferences

    val primaryQuotaWindowPreferenceStore: PrimaryQuotaWindowPreferenceStore
        get() = appContainer.primaryQuotaWindowPreferences

    val quotaHistoryClearUseCase: QuotaHistoryClearUseCase
        get() = appContainer.quotaHistoryClearUseCase

    val homeTrendHistoryLoader: HomeTrendHistoryLoader
        get() = appContainer.homeTrendHistoryLoader

    val backgroundRefreshStatusReader: SettingsBackgroundRefreshStatusReader
        get() = appContainer.backgroundRefreshStatusReader

    val settingsDiagnosticsReader: SettingsDiagnosticsReader
        get() = appContainer.settingsDiagnosticsReader

    val appUpdateChecker: AppUpdateCheckUseCase
        get() = appContainer.appUpdateChecker

    val appUpdateDownloader: AppUpdateDownloadUseCase
        get() = appContainer.appUpdateDownloader

    override val appUpdateCheck: AppUpdateCheckUseCase
        get() = appContainer.appUpdateChecker

    override val updatePreferenceStore: UpdatePreferenceStore
        get() = appContainer.updatePreferenceStore

    override val appUpdateNotifier: AppUpdateNotifier
        get() = appContainer.appUpdateNotifier

    override val currentVersionName: String
        get() = BuildConfig.VERSION_NAME

    val widgetQuotaStateLoader: WidgetQuotaStateLoader
        get() = appContainer.widgetQuotaStateLoader

    val apiKeyLoginUseCase: SessionLoginUseCase
        get() = appContainer.apiKeyLoginUseCase

    val cursorBrowserPoll: CursorBrowserPoll
        get() = appContainer.cursorBrowserPoll

    val currencyPreferenceReader: CurrencyPreferenceReader
        get() = appContainer.currencyPreferences

    val currencyPreferenceStore: CurrencyPreferenceStore
        get() = appContainer.currencyPreferences

    val exchangeRateReader: ExchangeRateReader
        get() = appContainer.exchangeRateRepository

    val notificationWindowChoicesLoader: NotificationWindowChoicesLoader
        get() = appContainer.notificationWindowChoicesLoader

    val appearancePreferenceStore: AppearancePreferenceStore
        get() = appContainer.appearancePreferences

    val initialThemeMode: ThemeMode
        get() = appContainer.initialThemeMode

    internal val debugFixtureBridge: com.kmnexus.quotameter.app.DebugFixtureBridge?
        get() = appContainer.debugFixtureBridge

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val storedLanguage = runBlocking(Dispatchers.IO) {
                suspendRunCatching {
                    appContainer.appearancePreferences.languagePreference.first()
                }.getOrDefault(LanguagePreference.System)
            }
            AppLocaleController.applyStartupLocale(this, storedLanguage)
            AppLocaleController.registerLegacyLocaleAppliedListener {
                triggerQuotaSurfaceRepublish()
            }
        } else {
            AppLocaleController.applyStartupLocale(this)
        }
        val scheduler = RefreshWorkScheduler.from(this)
        applicationScope.launch {
            appContainer.startupMaintenance.start(applicationScope)
            val minutes = suspendRunCatching {
                val prefs = appContainer.notificationPreferences.notificationPreferences()
                if (prefs.backgroundRefreshEnabled) prefs.backgroundRefreshIntervalMinutes else 0
            }.getOrDefault(DEFAULT_REFRESH_INTERVAL_MINUTES)
            scheduler.applyIntervalMinutes(minutes)
        }
        val updateScheduler = UpdateCheckWorkScheduler.from(this)
        applicationScope.launch {
            val autoCheck = suspendRunCatching {
                appContainer.updatePreferenceStore.preferences().autoCheckEnabled
            }.getOrDefault(true)
            updateScheduler.setAutoCheckEnabled(autoCheck)
        }
    }

    override fun onConfigurationChanged(newConfig: AndroidConfiguration) {
        super.onConfigurationChanged(newConfig)
        if (AppLocaleController.onConfigurationChanged(this, newConfig)) {
            triggerQuotaSurfaceRepublish()
        }
    }

    private fun triggerQuotaSurfaceRepublish() {
        applicationScope.launch {
            suspendRunCatching {
                appContainer.republishCurrentQuotaSurfaces()
            }
        }
    }

    override suspend fun activeQuotaRefreshAccounts(): List<ProviderAccount> =
        appContainer.activeQuotaRefreshAccounts()

    companion object {
        fun registerRefreshWork(scheduler: RefreshWorkScheduler) {
            scheduler.schedulePeriodicRefresh()
        }
    }
}
