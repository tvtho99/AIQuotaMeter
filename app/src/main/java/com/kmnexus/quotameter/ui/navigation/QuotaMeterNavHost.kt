package com.kmnexus.quotameter.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginController
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginNotifier
import com.kmnexus.quotameter.domain.auth.NoopDeviceCodeLoginController
import com.kmnexus.quotameter.domain.auth.NoopDeviceCodeLoginNotifier
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.auth.SessionLoginUseCase
import com.kmnexus.quotameter.domain.account.AccountDeleteUseCase
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.account.AccountRenameUseCase
import com.kmnexus.quotameter.domain.account.DefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.account.NoopAccountRenameUseCase
import com.kmnexus.quotameter.domain.account.NoopDefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceStore
import com.kmnexus.quotameter.domain.settings.NoopQuotaHistoryClearUseCase
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearUseCase
import com.kmnexus.quotameter.domain.settings.RetentionPreferenceStore
import com.kmnexus.quotameter.ui.account.AccountQuotaAlertEvaluationRequester
import com.kmnexus.quotameter.ui.account.AccountRefreshAllUseCase
import com.kmnexus.quotameter.ui.account.AccountRoute
import com.kmnexus.quotameter.ui.account.NoopAccountQuotaAlertEvaluationRequester
import com.kmnexus.quotameter.ui.account.NoopAccountRefreshAllUseCase
import com.kmnexus.quotameter.ui.auth.AddAccountEntryMode
import com.kmnexus.quotameter.ui.auth.AddAccountRoute
import com.kmnexus.quotameter.ui.auth.ApiKeyAuthRegion
import com.kmnexus.quotameter.ui.auth.ApiKeyAuthScreen
import com.kmnexus.quotameter.refresh.RefreshWorkScheduler
import com.kmnexus.quotameter.ui.auth.PkceAttemptStore
import com.kmnexus.quotameter.ui.auth.ProviderSelectionScreen
import com.kmnexus.quotameter.ui.auth.ProviderSelectionSheet
import com.kmnexus.quotameter.ui.auth.WebViewAuthConfig
import com.kmnexus.quotameter.ui.auth.WebViewAuthScreen
import com.kmnexus.quotameter.ui.components.QuotaMeterBackdrop
import com.kmnexus.quotameter.ui.components.LiquidGlassSurfaceRole
import com.kmnexus.quotameter.ui.components.QmLiquidGlassSurface
import com.kmnexus.quotameter.data.currency.ExchangeRateReader
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceReader
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceStore
import com.kmnexus.quotameter.domain.currency.CurrencyPreferences
import com.kmnexus.quotameter.domain.theme.AppearancePreferenceStore
import com.kmnexus.quotameter.ui.settings.NoopAppearancePreferenceStore
import com.kmnexus.quotameter.ui.settings.NoopCurrencyPreferenceStore
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import com.kmnexus.quotameter.ui.home.HomeRefreshUseCase
import com.kmnexus.quotameter.ui.home.HomeTrendHistoryLoader
import com.kmnexus.quotameter.ui.home.HomeRoute
import com.kmnexus.quotameter.ui.home.LocalHomeDisplayDependencies
import com.kmnexus.quotameter.ui.motion.QuotaMeterMotion
import com.kmnexus.quotameter.ui.motion.QuotaMeterPageCascade
import com.kmnexus.quotameter.ui.motion.rememberQuotaMeterAnimatorsEnabled
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.domain.update.AppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.NoopAppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.NoopAppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.NoopUpdatePreferenceStore
import com.kmnexus.quotameter.domain.update.UpdatePreferenceStore
import com.kmnexus.quotameter.update.UpdateCheckWorkScheduler
import com.kmnexus.quotameter.app.NotificationWindowChoicesLoader
import com.kmnexus.quotameter.ui.auth.CursorBrowserLoginScreen
import com.kmnexus.quotameter.ui.auth.CursorBrowserPoll
import com.kmnexus.quotameter.ui.auth.ManualAuthCodeFormat
import com.kmnexus.quotameter.ui.settings.InMemoryNotificationPreferenceStore
import com.kmnexus.quotameter.ui.settings.InMemoryRetentionPreferenceStore
import com.kmnexus.quotameter.ui.settings.SettingsRoute
import com.kmnexus.quotameter.ui.settings.SettingsViewModel
import com.kmnexus.quotameter.ui.settings.UpdatePrompt
import com.kmnexus.quotameter.ui.settings.SettingsDiagnosticsReader
import com.kmnexus.quotameter.ui.settings.DefaultSettingsDiagnosticsReader

@Composable
fun QuotaMeterNavHost(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    startDestination: String = QuotaMeterRoute.Home.route,
    deviceCodeLoginControllers: Map<ProviderId, DeviceCodeLoginController> = emptyMap(),
    deviceCodeLoginNotifiers: Map<ProviderId, DeviceCodeLoginNotifier> = emptyMap(),
    deviceCodeLoginNotifier: DeviceCodeLoginNotifier = NoopDeviceCodeLoginNotifier,
    accountListUseCase: AccountListUseCase,
    accountDeleteUseCase: AccountDeleteUseCase,
    defaultAccountSelectUseCase: DefaultAccountSelectUseCase = NoopDefaultAccountSelectUseCase,
    accountRenameUseCase: AccountRenameUseCase = NoopAccountRenameUseCase,
    accountQuotaAlertEvaluationRequester: AccountQuotaAlertEvaluationRequester =
        NoopAccountQuotaAlertEvaluationRequester,
    accountRefreshAllUseCase: AccountRefreshAllUseCase = NoopAccountRefreshAllUseCase,
    homeCurrentQuotaStateLoader: HomeCurrentQuotaStateLoader,
    homeRefreshUseCase: HomeRefreshUseCase,
    homeTrendHistoryLoader: HomeTrendHistoryLoader = HomeTrendHistoryLoader { _, _ -> emptyList() },
    currencyPreferenceReader: CurrencyPreferenceReader = object : CurrencyPreferenceReader {
        override suspend fun currencyPreferences() = CurrencyPreferences()
    },
    exchangeRateReader: ExchangeRateReader = object : ExchangeRateReader {
        override suspend fun currentRates() = null
    },

    retentionPreferenceStore: RetentionPreferenceStore = InMemoryRetentionPreferenceStore(),
    notificationPreferenceStore: NotificationPreferenceStore = InMemoryNotificationPreferenceStore(),
    backgroundRefreshStatusReader: com.kmnexus.quotameter.ui.settings.SettingsBackgroundRefreshStatusReader =
        com.kmnexus.quotameter.ui.settings.InMemoryBackgroundRefreshStatusReader(),
    settingsDiagnosticsReader: SettingsDiagnosticsReader = DefaultSettingsDiagnosticsReader,
    quotaHistoryClearUseCase: QuotaHistoryClearUseCase = NoopQuotaHistoryClearUseCase,
    appUpdateChecker: AppUpdateCheckUseCase = NoopAppUpdateCheckUseCase,
    appUpdateDownloader: AppUpdateDownloadUseCase = NoopAppUpdateDownloadUseCase,
    apiKeyLoginUseCase: SessionLoginUseCase? = null,
    cursorBrowserPoll: CursorBrowserPoll? = null,
    notificationWindowChoicesLoader: NotificationWindowChoicesLoader =
        NotificationWindowChoicesLoader { _, _ -> emptyList() },
    currencyPreferenceStore: CurrencyPreferenceStore = NoopCurrencyPreferenceStore,
    appearancePreferenceStore: AppearancePreferenceStore = NoopAppearancePreferenceStore,
    updatePreferenceStore: UpdatePreferenceStore = NoopUpdatePreferenceStore,
    launchDestinationValue: String? = null,
) {
    val settingsContext = LocalContext.current.applicationContext
    val settingsModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            accountListUseCase = accountListUseCase,
            retentionPreferenceStore = retentionPreferenceStore,
            notificationPreferenceStore = notificationPreferenceStore,
            backgroundRefreshStatusReader = backgroundRefreshStatusReader,
            diagnosticsReader = settingsDiagnosticsReader,
            quotaHistoryClearUseCase = quotaHistoryClearUseCase,
            appUpdateChecker = appUpdateChecker,
            appUpdateDownloader = appUpdateDownloader,
            backgroundRefreshScheduler = { minutes ->
                RefreshWorkScheduler.from(settingsContext).applyIntervalMinutes(minutes)
            },
            notificationWindowChoicesLoader = notificationWindowChoicesLoader,
            currencyPreferenceStore = currencyPreferenceStore,
            appearancePreferenceStore = appearancePreferenceStore,
            updatePreferenceStore = updatePreferenceStore,
            updateCheckScheduler = { enabled ->
                UpdateCheckWorkScheduler.from(settingsContext).setAutoCheckEnabled(enabled)
            },
        ),
    )
    UpdatePrompt(settingsModel, launchDestinationValue == QuotaMeterLaunchDestination.SettingsUpdate.value)

    val tabs = QuotaMeterRoute.bottomTabs
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: QuotaMeterRoute.Home.route

    var providerSheetVisible by remember { mutableStateOf(false) }

    fun navigateToAddAccount(entryMode: AddAccountEntryMode) {
        navController.navigate(QuotaMeterRoute.AddAccount.routeFor(entryMode))
    }

    fun navigateToProviderSelection() {
        providerSheetVisible = true
    }

    fun navigateToAccountAfterSave() {
        navController.navigate(QuotaMeterRoute.Account.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                inclusive = false
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
    }

    fun navigateToBottomTab(tab: QuotaMeterRoute) {
        providerSheetVisible = false
        if (tab == QuotaMeterRoute.Home) {
            val poppedToHome = navController.popBackStack(
                route = QuotaMeterRoute.Home.route,
                inclusive = false,
                saveState = true,
            )
            if (poppedToHome) return
        }
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun navigateBasedOnAuthType(providerId: com.kmnexus.quotameter.domain.model.ProviderId) {
        val config = com.kmnexus.quotameter.providers.ProviderRegistry.all
            .firstOrNull { it.providerId == providerId } ?: return
        val nextMode = when (config.authKind) {
            com.kmnexus.quotameter.providers.ProviderAuthKind.OAuthWebView ->
                AddAccountEntryMode.LoginToCodex
            com.kmnexus.quotameter.providers.ProviderAuthKind.ApiKeyImport ->
                AddAccountEntryMode.ApiKeyInput(providerId)
            com.kmnexus.quotameter.providers.ProviderAuthKind.CookieAuth ->
                AddAccountEntryMode.WebViewCookieAuth(providerId)
            com.kmnexus.quotameter.providers.ProviderAuthKind.OAuthPkceLogin ->
                AddAccountEntryMode.WebViewOAuthPkce(providerId)
            com.kmnexus.quotameter.providers.ProviderAuthKind.DeviceCodeLogin ->
                AddAccountEntryMode.DeviceCodeLogin(providerId)
        }
        navigateToAddAccount(nextMode)
    }

    fun navigateToRelogin(
        providerId: com.kmnexus.quotameter.domain.model.ProviderId,
        localAccountId: com.kmnexus.quotameter.domain.model.LocalAccountId,
        providerAccountId: String?,
    ) {
        val config = com.kmnexus.quotameter.providers.ProviderRegistry.all
            .firstOrNull { it.providerId == providerId } ?: return
        val nextMode = when (config.authKind) {
            com.kmnexus.quotameter.providers.ProviderAuthKind.OAuthWebView ->
                AddAccountEntryMode.CodexRelogin(providerAccountId, localAccountId)
            com.kmnexus.quotameter.providers.ProviderAuthKind.ApiKeyImport ->
                AddAccountEntryMode.ApiKeyInput(providerId, reloginAccountId = localAccountId)
            com.kmnexus.quotameter.providers.ProviderAuthKind.CookieAuth ->
                AddAccountEntryMode.WebViewCookieAuth(providerId, reloginAccountId = localAccountId)
            com.kmnexus.quotameter.providers.ProviderAuthKind.OAuthPkceLogin ->
                AddAccountEntryMode.WebViewOAuthPkce(providerId, reloginAccountId = localAccountId)
            com.kmnexus.quotameter.providers.ProviderAuthKind.DeviceCodeLogin ->
                AddAccountEntryMode.DeviceCodeLogin(
                    providerId = providerId,
                    reloginAccountId = localAccountId,
                    expectedProviderAccountId = providerAccountId,
                )
        }
        navigateToAddAccount(nextMode)
    }

    Box(modifier = modifier.fillMaxSize()) {
        QuotaMeterBackdrop(modifier = Modifier.fillMaxSize())
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
        ) { innerPadding ->
        @Composable
        fun AddAccountDestination(entryMode: AddAccountEntryMode) {
            when (entryMode) {
                is AddAccountEntryMode.ProviderSelection, AddAccountEntryMode.Choose -> {
                    QuotaMeterDestination(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = innerPadding,
                    ) {
                        ProviderSelectionScreen(
                            onProviderSelected = { providerId ->
                                navigateBasedOnAuthType(providerId)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
                is AddAccountEntryMode.LoginToCodex, is AddAccountEntryMode.CodexRelogin -> {
                    QuotaMeterDestination(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = innerPadding,
                    ) {
                        AddAccountRoute(
                            entryMode = entryMode,
                            deviceCodeLoginController = deviceCodeLoginControllers[
                                com.kmnexus.quotameter.providers.ProviderRegistry.CODEX,
                            ] ?: NoopDeviceCodeLoginController,
                            deviceCodeLoginNotifier = deviceCodeLoginNotifier,
                            onBackClick = { navController.popBackStack() },
                            onLoginSaved = { navigateToAccountAfterSave() },
                        )
                    }
                }
                is AddAccountEntryMode.DeviceCodeLogin -> {
                    QuotaMeterDestination(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = innerPadding,
                    ) {
                        AddAccountRoute(
                            entryMode = entryMode,
                            deviceCodeLoginController = deviceCodeLoginControllers[
                                entryMode.providerId,
                            ] ?: NoopDeviceCodeLoginController,
                            deviceCodeLoginNotifier = deviceCodeLoginNotifiers[
                                entryMode.providerId,
                            ] ?: deviceCodeLoginNotifier,
                            providerDisplayName = com.kmnexus.quotameter.providers.ProviderRegistry
                                .displayNameFor(entryMode.providerId),
                            onBackClick = { navController.popBackStack() },
                            onLoginSaved = { navigateToAccountAfterSave() },
                        )
                    }
                }
                is AddAccountEntryMode.ApiKeyInput -> {
                    QuotaMeterDestination(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = innerPadding,
                    ) {
                        val useCase = apiKeyLoginUseCase
                        if (useCase != null) {
                            val regions = remember(entryMode.providerId) {
                                when (entryMode.providerId.value) {
                                    "zai" -> listOf(
                                        ApiKeyAuthRegion("🇨🇳 中国站 (bigmodel.cn)", "https://open.bigmodel.cn"),
                                        ApiKeyAuthRegion("🌍 国际站 (z.ai)", "https://api.z.ai"),
                                    )
                                    "minimax" -> listOf(
                                        ApiKeyAuthRegion("🌍 国际站 (api.minimax.io)", "https://api.minimax.io"),
                                        ApiKeyAuthRegion("🇨🇳 中国站 (api.minimaxi.com)", "https://api.minimaxi.com"),
                                    )
                                    "kimi_code" -> listOf(
                                        ApiKeyAuthRegion("🇨🇳 中国站 (api.kimi.com)", "https://api.kimi.com"),
                                        ApiKeyAuthRegion("🌍 国际站 (api.kimi.ai)", "https://api.kimi.ai"),
                                    )
                                    else -> emptyList()
                                }
                            }
                            ApiKeyAuthScreen(
                                providerId = entryMode.providerId,
                                regions = regions,
                                isRelogin = entryMode.reloginAccountId != null,
                                onImportApiKey = { apiKey, label, apiBaseUrl ->
                                    val reloginAccountId = entryMode.reloginAccountId
                                    if (reloginAccountId != null) {
                                        useCase.reloginApiKey(
                                            localAccountId = reloginAccountId,
                                            apiKey = apiKey,
                                            apiBaseUrl = apiBaseUrl,
                                        ).map { }
                                    } else {
                                        useCase.importApiKey(
                                            providerId = entryMode.providerId,
                                            providerDisplayName = com.kmnexus.quotameter.providers.ProviderRegistry
                                                .displayNameFor(entryMode.providerId),
                                            apiKey = apiKey,
                                            label = label,
                                            apiBaseUrl = apiBaseUrl,
                                        ).map { }
                                    }
                                },
                                onBack = { navController.popBackStack() },
                                onSaved = { navigateToAccountAfterSave() },
                            )
                        } else {
                            StubAuthScreen(
                                title = "API Key — ${entryMode.providerId.value}",
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                }
                is AddAccountEntryMode.WebViewCookieAuth -> {
                    QuotaMeterDestination(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = innerPadding,
                    ) {
                        val useCase = apiKeyLoginUseCase
                        if (useCase != null) {
                            val cookieConfig = remember(entryMode.providerId) {
                                when (entryMode.providerId.value) {
                                    "cursor" -> WebViewAuthConfig.Cookie(
                                        providerId = entryMode.providerId,
                                        loginUrl = "https://cursor.com",
                                        cookieDomain = "cursor.com",
                                        targetCookieNames = listOf("WorkosCursorSessionToken"),
                                        extraCookieUrls = listOf("https://www.cursor.com"),
                                        allowedHostSuffixes = CURSOR_ALLOWED_HOSTS,
                                    )
                                    "kimi" -> WebViewAuthConfig.Cookie(
                                        providerId = entryMode.providerId,
                                        loginUrl = "https://www.kimi.com/code",
                                        cookieDomain = "www.kimi.com",
                                        targetCookieNames = listOf("kimi-auth"),
                                        autoCapture = false,
                                        cookiePaths = listOf(
                                            "/apiv2/kimi.gateway.billing.v1.BillingService/GetUsages",
                                            "/code/console",
                                            "/code",
                                        ),
                                        localStorageTokenKey = "access_token",
                                        tipResId = R.string.auth_tip_kimi,
                                        allowedHostSuffixes = KIMI_ALLOWED_HOSTS,
                                        injectOnLoadJs = KIMI_AUTO_CLICK_LOGIN_JS,
                                    )
                                    else -> null
                                }
                            }
                            if (cookieConfig != null) {
                                val submitCookie: suspend (String) -> Result<Unit> = { cookie ->
                                    val reloginAccountId = entryMode.reloginAccountId
                                    if (reloginAccountId != null) {
                                        useCase.reloginCookie(
                                            localAccountId = reloginAccountId,
                                            cookieValue = cookie,
                                        ).map { }
                                    } else {
                                        useCase.importCookie(
                                            providerId = entryMode.providerId,
                                            providerDisplayName = com.kmnexus.quotameter.providers.ProviderRegistry
                                                .displayNameFor(entryMode.providerId),
                                            cookieValue = cookie,
                                        ).map { }
                                    }
                                }
                                if (entryMode.providerId.value == "cursor" && cursorBrowserPoll != null) {
                                    CursorBrowserLoginScreen(
                                        cookieFallbackConfig = cookieConfig,
                                        pollOnce = cursorBrowserPoll,
                                        onSessionExtracted = submitCookie,
                                        onBack = { navController.popBackStack() },
                                        onSaved = { navigateToAccountAfterSave() },
                                    )
                                } else {
                                    WebViewAuthScreen(
                                        config = cookieConfig,
                                        onCredentialExtracted = { cookie, _ -> submitCookie(cookie) },
                                        onBack = { navController.popBackStack() },
                                        onSaved = { navigateToAccountAfterSave() },
                                    )
                                }
                            } else {
                                StubAuthScreen(
                                    title = "Web Login — ${entryMode.providerId.value}",
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        } else {
                            StubAuthScreen(
                                title = "Web Login — ${entryMode.providerId.value}",
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                }
                is AddAccountEntryMode.WebViewOAuthPkce -> {
                    QuotaMeterDestination(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = innerPadding,
                    ) {
                        val useCase = apiKeyLoginUseCase
                        if (useCase != null) {
                            val pkceStore: PkceAttemptStore = viewModel()
                            val loginNotifier = deviceCodeLoginNotifiers[entryMode.providerId]
                                ?: NoopDeviceCodeLoginNotifier
                            var attemptNonce by rememberSaveable(
                                entryMode.providerId.value,
                                entryMode.reloginAccountId?.value,
                            ) { mutableIntStateOf(0) }
                            val connectedAccounts by pkceStore.connectedAccounts.collectAsState()
                            val pkceParams = remember(
                                entryMode.providerId,
                                entryMode.reloginAccountId,
                                attemptNonce,
                            ) {
                                pkceStore.paramsFor(
                                    PkceAttemptStore.AttemptKey(
                                        providerId = entryMode.providerId,
                                        reloginAccountId = entryMode.reloginAccountId,
                                        nonce = attemptNonce,
                                    ),
                                )
                            }
                            val (codeVerifier, codeChallenge, state) = pkceParams

                            val pkceConfig = remember(
                                entryMode.providerId,
                                entryMode.reloginAccountId,
                                attemptNonce,
                                pkceParams,
                            ) {
                                buildPkceAuthConfig(
                                    providerId = entryMode.providerId,
                                    codeChallenge = codeChallenge,
                                    state = state,
                                    allowAddAnother = entryMode.reloginAccountId == null,
                                    onSessionCleared = { attemptNonce += 1 },
                                )
                            }
                            if (pkceConfig != null) {
                                WebViewAuthScreen(
                                    config = pkceConfig,
                                    onCredentialExtracted = { code, redirectUri ->
                                        val reloginAccountId = entryMode.reloginAccountId
                                        if (reloginAccountId != null) {
                                            useCase.reloginOAuthPkce(
                                                localAccountId = reloginAccountId,
                                                code = code,
                                                verifier = codeVerifier,
                                                redirectUri = redirectUri.orEmpty(),
                                            ).map { savedAccount ->
                                                loginNotifier.connected(savedAccount.displayName)
                                            }
                                        } else {
                                            useCase.importOAuthPkce(
                                                providerId = entryMode.providerId,
                                                providerDisplayName = com.kmnexus.quotameter.providers.ProviderRegistry
                                                    .displayNameFor(entryMode.providerId),
                                                code = code,
                                                verifier = codeVerifier,
                                                redirectUri = redirectUri.orEmpty(),
                                            ).map { savedAccount ->
                                                pkceStore.recordConnectedAccount(savedAccount.displayName)
                                                loginNotifier.connected(savedAccount.displayName)
                                            }
                                        }
                                    },
                                    onBack = {
                                        if (connectedAccounts.isNotEmpty()) {
                                            navigateToAccountAfterSave()
                                        } else {
                                            navController.popBackStack()
                                        }
                                    },
                                    onSaved = { navigateToAccountAfterSave() },
                                    connectedAccounts = connectedAccounts,
                                )
                            } else {
                                StubAuthScreen(
                                    title = "OAuth PKCE — ${entryMode.providerId.value}",
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        } else {
                            StubAuthScreen(
                                title = "OAuth PKCE — ${entryMode.providerId.value}",
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                }
            }
        }

        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize(),
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable(QuotaMeterRoute.Home.route) {
                QuotaMeterDestination(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = innerPadding,
                ) {
                    val homeDisplayDependencies = LocalHomeDisplayDependencies.current
                    HomeRoute(
                        currentQuotaStateLoader = homeCurrentQuotaStateLoader,
                        refreshUseCase = homeRefreshUseCase,
                        trendHistoryLoader = homeTrendHistoryLoader,
                        notificationPreferenceReader = notificationPreferenceStore,
                        currencyPreferenceReader = currencyPreferenceReader,
                        exchangeRateReader = exchangeRateReader,
                        accountListUseCase = accountListUseCase,
                        defaultAccountSelectUseCase = defaultAccountSelectUseCase,
                        displayPreferenceStore = homeDisplayDependencies.displayPreferenceStore,
                        providerQuotaStatesLoader = homeDisplayDependencies.providerQuotaStatesLoader,
                        providerRefreshUseCase = homeDisplayDependencies.providerRefreshUseCase,
                        onLoginClick = { navigateToProviderSelection() },
                        onReloginAccount = { providerId, localAccountId, providerAccountId ->
                            navigateToRelogin(providerId, localAccountId, providerAccountId)
                        },
                    )
                }
            }
            composable(QuotaMeterRoute.Account.route) {
                QuotaMeterDestination(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = innerPadding,
                ) {
                    AccountRoute(
                        accountListUseCase = accountListUseCase,
                        accountDeleteUseCase = accountDeleteUseCase,
                        accountRenameUseCase = accountRenameUseCase,
                        notificationPreferenceStore = notificationPreferenceStore,
                        quotaAlertEvaluationRequester = accountQuotaAlertEvaluationRequester,
                        refreshAllUseCase = accountRefreshAllUseCase,
                        currencyPreferenceReader = currencyPreferenceReader,
                        exchangeRateReader = exchangeRateReader,
                        onLoginToCodexClick = { navigateToProviderSelection() },
                        onAddAccountClick = { navigateToProviderSelection() },
                        onReloginAccount = { providerId, localAccountId, providerAccountId ->
                            navigateToRelogin(providerId, localAccountId, providerAccountId)
                        },
                    )
                }
            }
            composable(QuotaMeterRoute.Settings.route) {
                QuotaMeterDestination(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = innerPadding,
                ) {
                    SettingsRoute(viewModel = settingsModel)
                }
            }
            composable(QuotaMeterRoute.AddAccount.route) {
                AddAccountDestination(entryMode = AddAccountEntryMode.Choose)
            }
            composable(
                route = QuotaMeterRoute.AddAccount.routeWithEntryMode,
                arguments = listOf(
                    navArgument(QuotaMeterRoute.AddAccount.ENTRY_MODE_ARG) {
                        type = NavType.StringType
                    },
                ),
            ) { backStackEntry ->
                AddAccountDestination(
                    entryMode = AddAccountEntryMode.fromRouteValue(
                        backStackEntry.arguments?.getString(QuotaMeterRoute.AddAccount.ENTRY_MODE_ARG),
                    ),
                )
            }
        }
        }
        val showBottomBar = tabs.any { it.route == currentRoute }
        if (showBottomBar) {
        QuotaMeterBottomBar(
            modifier = Modifier.align(Alignment.BottomCenter),
            tabs = tabs,
            currentRoute = currentRoute,
            onTabSelected = ::navigateToBottomTab,
        )
        }
        ProviderSelectionSheet(
            visible = providerSheetVisible,
            onProviderSelected = { providerId ->
                providerSheetVisible = false
                navigateBasedOnAuthType(providerId)
            },
            onDismiss = { providerSheetVisible = false },
        )
    }
}

@Composable
private fun QuotaMeterDestination(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        QuotaMeterBackdrop(modifier = Modifier.fillMaxSize())
        QuotaMeterPageCascade(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
        ) {
            content()
        }
    }
}

@Composable
private fun QuotaMeterBottomBar(
    modifier: Modifier = Modifier,
    tabs: List<QuotaMeterRoute>,
    currentRoute: String,
    onTabSelected: (QuotaMeterRoute) -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(
                Brush.verticalGradient(
                    0.00f to Color.Transparent,
                    0.24f to Color.Transparent,
                    0.58f to QuotaMeterTheme.colors.neutral.copy(alpha = 0.54f),
                    1.00f to QuotaMeterTheme.colors.neutralAlt.copy(alpha = 0.90f),
                ),
            )
            .padding(
                top = QuotaMeterSpacing.xxl,
                start = QuotaMeterSpacing.xl,
                end = QuotaMeterSpacing.xl,
                bottom = QuotaMeterSpacing.md,
            ),
        contentAlignment = Alignment.Center,
    ) {
        QmLiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(68.dp),
            role = LiquidGlassSurfaceRole.Navigation,
            cornerRadius = 34.dp,
            contentPadding = PaddingValues(5.dp),
        ) {
            val currentIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
            val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
            ) {
                val tabSpacing = QuotaMeterSpacing.xs
                val indicatorGeometry = QuotaMeterMotion.bottomTabIndicatorGeometry(
                    selectedIndex = currentIndex,
                    tabCount = tabs.size,
                    containerWidth = maxWidth.value,
                    itemSpacing = tabSpacing.value,
                )
                val indicatorStyle = QuotaMeterMotion.bottomTabIndicatorStyle()
                val indicatorOffset by animateDpAsState(
                    targetValue = indicatorGeometry.offset.dp,
                    animationSpec = if (animatorsEnabled) {
                        tween(
                            durationMillis = QuotaMeterMotion.BottomTabDurationMillis,
                            easing = FastOutSlowInEasing,
                        )
                    } else {
                        snap()
                    },
                    label = "bottom_tab_indicator_offset",
                )
                val indicatorWidth by animateDpAsState(
                    targetValue = indicatorGeometry.width.dp,
                    animationSpec = if (animatorsEnabled) {
                        tween(
                            durationMillis = QuotaMeterMotion.BottomTabDurationMillis,
                            easing = FastOutSlowInEasing,
                        )
                    } else {
                        snap()
                    },
                    label = "bottom_tab_indicator_width",
                )
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(indicatorWidth)
                        .height(56.dp)
                        .align(Alignment.CenterStart)
                        .clip(QuotaMeterShapes.lg)
                        .background(
                            if (QuotaMeterTheme.colors.isDark) {
                                Color.White.copy(alpha = 0.12f)
                            } else {
                                indicatorStyle.color.copy(alpha = indicatorStyle.alpha)
                            },
                        ),
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(tabSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        QuotaMeterBottomBarItem(
                            tab = tab,
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    onTabSelected(tab)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.QuotaMeterBottomBarItem(
    tab: QuotaMeterRoute,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
    val tabInteractionSource = remember { MutableInteractionSource() }
    val tabPressIndication = if (QuotaMeterMotion.bottomTabPressIndicationEnabled()) {
        LocalIndication.current
    } else {
        null
    }
    val colorAnimationSpec = if (animatorsEnabled) {
        tween<Color>(
            durationMillis = QuotaMeterMotion.BottomTabDurationMillis,
            easing = FastOutSlowInEasing,
        )
    } else {
        snap()
    }
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            QuotaMeterTheme.colors.accent
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = colorAnimationSpec,
        label = "bottom_tab_content_color",
    )
    val iconScale by animateFloatAsState(
        targetValue = QuotaMeterMotion.bottomTabScale(selected),
        animationSpec = if (animatorsEnabled) {
            tween(
                durationMillis = QuotaMeterMotion.BottomTabDurationMillis,
                easing = FastOutSlowInEasing,
            )
        } else {
            snap()
        },
        label = "bottom_tab_icon_scale",
    )
    Column(
        modifier = Modifier
            .weight(1f)
            .height(56.dp)
            .clip(QuotaMeterShapes.lg)
            .selectable(
                selected = selected,
                interactionSource = tabInteractionSource,
                indication = tabPressIndication,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(tab.iconResId),
            contentDescription = stringResource(tab.contentDescriptionResId),
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
            tint = contentColor,
        )
        Text(
            text = stringResource(tab.labelResId),
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
        )
    }
}

private val CURSOR_ALLOWED_HOSTS = setOf(
    "cursor.com",
    "cursor.sh",
    "workos.com",
    "workos.imgix.net",
    "accounts.google.com",
    "github.com",
    "appleid.apple.com",
    "challenges.cloudflare.com",
    "hcaptcha.com",
    "turnstile.com",
    "gstatic.com",
)

private val KIMI_ALLOWED_HOSTS = setOf(
    "kimi.com",
    "moonshot.cn",
    "accounts.google.com",
    "appleid.apple.com",
    "challenges.cloudflare.com",
    "gstatic.com",
)

private val KIMI_AUTO_CLICK_LOGIN_JS = """
    if(location.origin==='https://www.kimi.com'&&!document.querySelector('input[type=tel]')){
      var t=[].slice.call(document.querySelectorAll('a,button,[role=button]'))
        .filter(function(e){return /登录|登入|log\s*in|sign\s*in/i.test(e.textContent||'')})[0];
      if(t)t.click();
    }
""".trimIndent()

private const val CLAUDE_OAUTH_CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e"
private const val CLAUDE_OAUTH_ENDPOINT = "https://claude.ai/oauth/authorize"
private const val CLAUDE_MANUAL_PASTE_REDIRECT_URI = "https://console.anthropic.com/oauth/code/callback"
private const val CLAUDE_OAUTH_SCOPE = "org:create_api_key user:profile user:inference"
private const val ANTIGRAVITY_OAUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
private const val ANTIGRAVITY_MANUAL_PASTE_REDIRECT_URI = "https://antigravity.google/oauth-callback"
private const val ANTIGRAVITY_OAUTH_CLIENT_ID =
    "1071006060591-tmhssin2h21lcre235vtolojh4g403ep.apps.googleusercontent.com"
private const val ANTIGRAVITY_OAUTH_SCOPE =
    "https://www.googleapis.com/auth/cloud-platform " +
        "https://www.googleapis.com/auth/userinfo.email " +
        "https://www.googleapis.com/auth/userinfo.profile " +
        "https://www.googleapis.com/auth/cclog " +
        "https://www.googleapis.com/auth/experimentsandconfigs"

internal fun buildClaudeAuthorizationUrl(
    redirectUri: String,
    codeChallenge: String,
    state: String,
): String =
    buildOAuthUrl(
        CLAUDE_OAUTH_ENDPOINT,
        CLAUDE_OAUTH_CLIENT_ID,
        redirectUri,
        CLAUDE_OAUTH_SCOPE,
        codeChallenge,
        state,
    ) + "&code=true"

internal fun buildAntigravityAuthorizationUrl(
    redirectUri: String,
    codeChallenge: String,
    state: String,
): String =
    buildOAuthUrl(
        ANTIGRAVITY_OAUTH_ENDPOINT,
        ANTIGRAVITY_OAUTH_CLIENT_ID,
        redirectUri,
        ANTIGRAVITY_OAUTH_SCOPE,
        codeChallenge,
        state,
    ) + "&access_type=offline&prompt=select_account%20consent"

private fun buildPkceAuthConfig(
    providerId: ProviderId,
    codeChallenge: String,
    state: String,
    allowAddAnother: Boolean = false,
    onSessionCleared: () -> Unit,
): WebViewAuthConfig? =
    when (providerId.value) {
        "claude" -> WebViewAuthConfig.OAuthLoopback(
            providerId = providerId,
            expectedState = state,
            authorizationUrlForRedirect = { redirectUri ->
                buildClaudeAuthorizationUrl(
                    redirectUri = redirectUri,
                    codeChallenge = codeChallenge,
                    state = state,
                )
            },
            allowAddAnother = false,
            appendStateToCode = true,
            redirectHost = "localhost",
            manualPasteAuthorizationUrl = buildClaudeAuthorizationUrl(
                redirectUri = CLAUDE_MANUAL_PASTE_REDIRECT_URI,
                codeChallenge = codeChallenge,
                state = state,
            ),
            manualPasteRedirectUri = CLAUDE_MANUAL_PASTE_REDIRECT_URI,
            onStartAnotherAttempt = onSessionCleared,
        )
        "antigravity" -> WebViewAuthConfig.OAuthLoopback(
            providerId = providerId,
            expectedState = state,
            authorizationUrlForRedirect = { redirectUri ->
                buildAntigravityAuthorizationUrl(
                    redirectUri = redirectUri,
                    codeChallenge = codeChallenge,
                    state = state,
                )
            },
            allowAddAnother = allowAddAnother,
            manualPasteAuthorizationUrl = buildAntigravityAuthorizationUrl(
                redirectUri = ANTIGRAVITY_MANUAL_PASTE_REDIRECT_URI,
                codeChallenge = codeChallenge,
                state = state,
            ),
            manualPasteRedirectUri = ANTIGRAVITY_MANUAL_PASTE_REDIRECT_URI,
            manualPasteFormat = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            onStartAnotherAttempt = onSessionCleared,
        )
        else -> null
    }

private fun buildOAuthUrl(
    endpoint: String,
    clientId: String,
    redirectUri: String,
    scope: String,
    codeChallenge: String,
    state: String,
): String =
    "$endpoint?" +
        "client_id=${java.net.URLEncoder.encode(clientId, "UTF-8")}" +
        "&redirect_uri=${java.net.URLEncoder.encode(redirectUri, "UTF-8")}" +
        "&response_type=code" +
        "&scope=${java.net.URLEncoder.encode(scope, "UTF-8")}" +
        "&state=$state" +
        "&code_challenge=$codeChallenge" +
        "&code_challenge_method=S256"
