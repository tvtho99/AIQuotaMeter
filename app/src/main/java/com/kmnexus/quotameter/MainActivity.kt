package com.kmnexus.quotameter

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmnexus.quotameter.core.i18n.AppLocaleController
import com.kmnexus.quotameter.domain.theme.resolveDarkAppearance
import com.kmnexus.quotameter.ui.home.HomeDisplayDependencies
import com.kmnexus.quotameter.ui.home.LocalHomeDisplayDependencies
import com.kmnexus.quotameter.ui.navigation.QuotaMeterNavHost
import com.kmnexus.quotameter.ui.navigation.QuotaMeterRoute
import com.kmnexus.quotameter.ui.theme.QuotaMeterFontScheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleController.wrapContextForLegacyApi(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val quotaMeterApp = application as QuotaMeterApp
        val launchDestinationValue = intent?.getStringExtra(QuotaMeterRoute.EXTRA_LAUNCH_DESTINATION)
        val startDestination = QuotaMeterRoute.startRouteForLaunchDestination(launchDestinationValue)
        setContent {
            val themeMode by quotaMeterApp.appearancePreferenceStore.themeMode
                .collectAsStateWithLifecycle(initialValue = quotaMeterApp.initialThemeMode)
            val darkAppearance = resolveDarkAppearance(themeMode, isSystemInDarkTheme())

            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkAppearance
                    controller.isAppearanceLightNavigationBars = !darkAppearance
                }
            }

            QuotaMeterTheme(themeMode = themeMode, fontScheme = QuotaMeterFontScheme.MonoFocusGeistMono) {
                QuotaMeterRootContent(
                    quotaMeterApp = quotaMeterApp,
                    startDestination = startDestination,
                    launchDestinationValue = launchDestinationValue,
                )
            }
        }
    }
}

@Composable
private fun QuotaMeterRootContent(
    quotaMeterApp: QuotaMeterApp,
    startDestination: String,
    launchDestinationValue: String?,
) {
    val homeDisplayDependencies = remember(quotaMeterApp) {
        HomeDisplayDependencies(
            displayPreferenceStore = quotaMeterApp.homeDisplayPreferenceStore,
            providerQuotaStatesLoader = quotaMeterApp.homeProviderQuotaStatesLoader,
            providerRefreshUseCase = quotaMeterApp.homeProviderRefreshUseCase,
        )
    }
    CompositionLocalProvider(
        LocalHomeDisplayDependencies provides homeDisplayDependencies,
    ) {
        QuotaMeterNavHost(
            startDestination = startDestination,
            launchDestinationValue = launchDestinationValue,
            updatePreferenceStore = quotaMeterApp.updatePreferenceStore,
            deviceCodeLoginControllers = quotaMeterApp.deviceCodeLoginControllers,
            deviceCodeLoginNotifiers = quotaMeterApp.deviceCodeLoginNotifiers,
            deviceCodeLoginNotifier = quotaMeterApp.deviceCodeLoginNotifier,
            accountListUseCase = quotaMeterApp.accountListUseCase,
            accountDeleteUseCase = quotaMeterApp.accountDeleteUseCase,
            defaultAccountSelectUseCase = quotaMeterApp.defaultAccountSelectUseCase,
            accountRenameUseCase = quotaMeterApp.accountRenameUseCase,
            accountQuotaAlertEvaluationRequester = quotaMeterApp.accountQuotaAlertEvaluationRequester,
            accountRefreshAllUseCase = quotaMeterApp.accountRefreshAllUseCase,
            homeCurrentQuotaStateLoader = quotaMeterApp.homeCurrentQuotaStateLoader,
            homeRefreshUseCase = quotaMeterApp.homeRefreshUseCase,
            homeTrendHistoryLoader = quotaMeterApp.homeTrendHistoryLoader,
            retentionPreferenceStore = quotaMeterApp.retentionPreferenceStore,
            notificationPreferenceStore = quotaMeterApp.notificationPreferenceStore,
            backgroundRefreshStatusReader = quotaMeterApp.backgroundRefreshStatusReader,
            settingsDiagnosticsReader = quotaMeterApp.settingsDiagnosticsReader,
            quotaHistoryClearUseCase = quotaMeterApp.quotaHistoryClearUseCase,
            appUpdateChecker = quotaMeterApp.appUpdateChecker,
            appUpdateDownloader = quotaMeterApp.appUpdateDownloader,
            apiKeyLoginUseCase = quotaMeterApp.apiKeyLoginUseCase,
            cursorBrowserPoll = quotaMeterApp.cursorBrowserPoll,
            currencyPreferenceReader = quotaMeterApp.currencyPreferenceReader,
            exchangeRateReader = quotaMeterApp.exchangeRateReader,
            notificationWindowChoicesLoader = quotaMeterApp.notificationWindowChoicesLoader,
            currencyPreferenceStore = quotaMeterApp.currencyPreferenceStore,
            appearancePreferenceStore = quotaMeterApp.appearancePreferenceStore,
        )
    }
}
