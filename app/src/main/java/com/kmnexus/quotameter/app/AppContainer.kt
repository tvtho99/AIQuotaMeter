package com.kmnexus.quotameter.app

import android.content.Context
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.kmnexus.quotameter.BuildConfig
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.data.local.db.QuotaMeterDatabase
import com.kmnexus.quotameter.data.preferences.CurrentAccountPreferences
import com.kmnexus.quotameter.data.preferences.CurrentAccountReader
import com.kmnexus.quotameter.data.preferences.HomeDisplayPreferencesDataStore
import com.kmnexus.quotameter.data.preferences.NotificationPreferencesDataStore
import com.kmnexus.quotameter.data.preferences.PrimaryQuotaWindowPreferences
import com.kmnexus.quotameter.data.preferences.RetentionPreferences
import com.kmnexus.quotameter.data.preferences.UpdatePreferencesDataStore
import com.kmnexus.quotameter.data.repository.AccountDeletionRepository
import com.kmnexus.quotameter.data.repository.AccountListRepository
import com.kmnexus.quotameter.data.repository.AccountMutationRepository
import com.kmnexus.quotameter.data.repository.GitHubReleaseAppUpdateChecker
import com.kmnexus.quotameter.data.repository.QuotaHistoryClearRepository
import com.kmnexus.quotameter.data.repository.RetentionCleanupRepository
import com.kmnexus.quotameter.data.repository.RoomNotificationAlertStateStore
import com.kmnexus.quotameter.data.repository.RoomCodexSessionImportPersistence
import com.kmnexus.quotameter.data.repository.RoomQuotaSnapshotStore
import com.kmnexus.quotameter.data.repository.RoomRefreshAccountStatusStore
import com.kmnexus.quotameter.data.repository.RoomRefreshAttemptStore
import com.kmnexus.quotameter.data.secure.AesGcmPayloadCipher
import com.kmnexus.quotameter.data.secure.AndroidKeystoreSecretKeyProvider
import com.kmnexus.quotameter.data.secure.FileSecureSessionStore
import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.account.AccountDeleteUseCase
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.account.AccountRenameUseCase
import com.kmnexus.quotameter.domain.account.DefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.account.AccountSwitchRefreshRequester
import com.kmnexus.quotameter.domain.auth.SessionLoginUseCase
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginController
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginDiagnosticsReader
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginNotifier
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.RefreshAttemptId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStateFactory
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceStore
import com.kmnexus.quotameter.domain.settings.PrimaryQuotaWindowPreferenceStore
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateNotifier
import com.kmnexus.quotameter.domain.update.UpdatePreferenceStore
import com.kmnexus.quotameter.notification.AndroidAppUpdateNotifier
import com.kmnexus.quotameter.notification.AndroidNotificationRequestOptionsReader
import com.kmnexus.quotameter.notification.AndroidDeviceCodeLoginNotifier
import com.kmnexus.quotameter.notification.AndroidNotificationSink
import com.kmnexus.quotameter.notification.AccountErrorEventReader
import com.kmnexus.quotameter.notification.AccountErrorPolicy
import com.kmnexus.quotameter.notification.CurrentQuotaNotificationPublisher
import com.kmnexus.quotameter.notification.NotificationAccountTargetResolver
import com.kmnexus.quotameter.notification.NotificationTargetBoundary
import com.kmnexus.quotameter.notification.NotificationPreferenceAlertThresholdsReader
import com.kmnexus.quotameter.notification.NotificationPreferenceQuotaAlertWindowReader
import com.kmnexus.quotameter.providers.SessionImportRouter
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.providers.common.auth.OAuthTokenClient
import com.kmnexus.quotameter.providers.codex.CodexRefreshProvider
import com.kmnexus.quotameter.providers.codex.CodexSessionCipher
import com.kmnexus.quotameter.providers.codex.CodexTokenRefresh
import com.kmnexus.quotameter.providers.codex.CodexUsageFetcher
import com.kmnexus.quotameter.providers.codex.auth.CodexSessionImporter
import com.kmnexus.quotameter.providers.codex.auth.CodexDeviceCodeClient
import com.kmnexus.quotameter.providers.codex.auth.CodexDeviceCodeLoginController
import com.kmnexus.quotameter.providers.codex.auth.CodexDeviceCodeLoginUseCase
import com.kmnexus.quotameter.providers.codex.auth.CodexOAuthTokenExchanger
import com.kmnexus.quotameter.providers.codex.auth.CodexTokenRefresher
import com.kmnexus.quotameter.providers.codex.auth.DeviceCodeChallenge
import com.kmnexus.quotameter.providers.codex.auth.DeviceCodeLoginAttemptId
import com.kmnexus.quotameter.providers.codex.mapper.CodexUsageMapper
import com.kmnexus.quotameter.providers.codex.network.CodexUsageClient
import com.kmnexus.quotameter.providers.codex.session.AndroidKeystoreCodexSessionCipher
import com.kmnexus.quotameter.providers.codex.session.CodexSessionPayload
import com.kmnexus.quotameter.providers.deepseek.DeepSeekRefreshProvider
import com.kmnexus.quotameter.providers.deepseek.auth.DeepSeekSessionImporter
import com.kmnexus.quotameter.providers.deepseek.network.DeepSeekBalanceClient
import com.kmnexus.quotameter.providers.zai.ZaiRefreshProvider
import com.kmnexus.quotameter.providers.zai.auth.ZaiSessionImporter
import com.kmnexus.quotameter.providers.zai.network.ZaiQuotaClient
import com.kmnexus.quotameter.providers.minimax.MiniMaxRefreshProvider
import com.kmnexus.quotameter.providers.minimax.auth.MiniMaxSessionImporter
import com.kmnexus.quotameter.providers.minimax.network.MiniMaxUsageClient
import com.kmnexus.quotameter.providers.cursor.CursorRefreshProvider
import com.kmnexus.quotameter.providers.cursor.auth.CursorBrowserLoginClient
import com.kmnexus.quotameter.providers.cursor.auth.CursorSessionImporter
import com.kmnexus.quotameter.providers.cursor.auth.CursorSessionRenewer
import com.kmnexus.quotameter.providers.cursor.network.CursorUsageClient
import com.kmnexus.quotameter.ui.auth.CursorBrowserPoll
import com.kmnexus.quotameter.ui.auth.CursorBrowserPollStatus
import com.kmnexus.quotameter.providers.kimi.KimiRefreshProvider
import com.kmnexus.quotameter.providers.kimi.auth.KimiSessionImporter
import com.kmnexus.quotameter.providers.kimi.network.KimiQuotaClient
import com.kmnexus.quotameter.providers.kimicode.KimiCodeRefreshProvider
import com.kmnexus.quotameter.providers.kimicode.auth.KimiCodeSessionImporter
import com.kmnexus.quotameter.providers.kimicode.network.KimiCodeUsageClient
import com.kmnexus.quotameter.providers.zaibalance.ZaiBalanceRefreshProvider
import com.kmnexus.quotameter.providers.zaibalance.auth.ZaiBalanceSessionImporter
import com.kmnexus.quotameter.providers.zaibalance.network.ZaiBalanceClient
import com.kmnexus.quotameter.providers.claude.ClaudeRefreshProvider
import com.kmnexus.quotameter.providers.claude.auth.ClaudeSessionImporter
import com.kmnexus.quotameter.providers.claude.network.ClaudeUsageClient
import com.kmnexus.quotameter.providers.antigravity.AntigravityRefreshProvider
import com.kmnexus.quotameter.providers.antigravity.auth.AntigravitySessionImporter
import com.kmnexus.quotameter.providers.antigravity.auth.ExistingAntigravityAccountLookup
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityQuotaClient
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityUserInfoClient
import com.kmnexus.quotameter.providers.grok.GrokRefreshProvider
import com.kmnexus.quotameter.providers.grok.GrokSessionCipher
import com.kmnexus.quotameter.providers.grok.GrokBillingFetcher
import com.kmnexus.quotameter.providers.grok.GrokTokenRefresh
import com.kmnexus.quotameter.providers.grok.auth.GrokDeviceCodeLoginAttemptId
import com.kmnexus.quotameter.providers.grok.auth.GrokDeviceCodeLoginController
import com.kmnexus.quotameter.providers.grok.auth.GrokLoginIdentity
import com.kmnexus.quotameter.providers.grok.auth.GrokOAuthToken
import com.kmnexus.quotameter.providers.grok.auth.GrokSessionImporter
import com.kmnexus.quotameter.providers.grok.auth.GrokTokenRefresher
import com.kmnexus.quotameter.providers.grok.network.GrokBillingClient
import com.kmnexus.quotameter.providers.grok.network.GrokDeviceCodeChallenge
import com.kmnexus.quotameter.providers.grok.network.GrokDeviceCodeClient
import com.kmnexus.quotameter.providers.grok.network.GrokOAuthDiscoveryClient
import com.kmnexus.quotameter.providers.grok.session.GrokSessionPayload
import com.kmnexus.quotameter.data.currency.ExchangeRateClient
import com.kmnexus.quotameter.data.currency.ExchangeRateRepository
import com.kmnexus.quotameter.data.preferences.CurrencyPreferencesDataStore
import com.kmnexus.quotameter.refresh.AttemptIdProvider
import com.kmnexus.quotameter.refresh.CompositeCurrentQuotaStatePublisher
import com.kmnexus.quotameter.refresh.CompositeRefreshProvider
import com.kmnexus.quotameter.refresh.CurrentQuotaStatePublisher
import com.kmnexus.quotameter.refresh.ExchangeRateRefresher
import com.kmnexus.quotameter.refresh.MultiAccountRefreshRunner
import com.kmnexus.quotameter.refresh.RefreshCoordinator
import com.kmnexus.quotameter.refresh.PerAccountQuotaEffectPublisher
import com.kmnexus.quotameter.refresh.SelectedAccountReader
import com.kmnexus.quotameter.ui.account.AccountRefreshAllUseCase
import com.kmnexus.quotameter.refresh.RefreshProvider
import com.kmnexus.quotameter.ui.account.AccountQuotaAlertEvaluationRequester
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import com.kmnexus.quotameter.ui.home.HomeProviderQuotaStatesLoader
import com.kmnexus.quotameter.ui.home.HomeProviderRefreshUseCase
import com.kmnexus.quotameter.ui.home.HomeRefreshUseCase
import com.kmnexus.quotameter.ui.settings.SettingsBackgroundRefreshStatusReader
import com.kmnexus.quotameter.ui.settings.SettingsDiagnosticsReader
import com.kmnexus.quotameter.widget.WidgetDeletedAccountStateCleaner
import com.kmnexus.quotameter.widget.WidgetQuotaStateUpdater
import com.kmnexus.quotameter.widget.WidgetQuotaStateLoader
import com.kmnexus.quotameter.ui.home.HomeTrendHistoryLoader
import java.security.GeneralSecurityException
import java.time.Clock
import java.time.Instant
import java.util.UUID
import com.kmnexus.quotameter.data.preferences.AppearancePreferences
import com.kmnexus.quotameter.domain.theme.AppearancePreferenceStore
import com.kmnexus.quotameter.domain.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class AppContainer private constructor(
    val refreshCoordinator: RefreshCoordinator,
    val accountListUseCase: AccountListUseCase,
    val accountDeleteUseCase: AccountDeleteUseCase,
    val defaultAccountSelectUseCase: DefaultAccountSelectUseCase,
    val accountRenameUseCase: AccountRenameUseCase,
    val accountQuotaAlertEvaluationRequester: AccountQuotaAlertEvaluationRequester,
    val homeCurrentQuotaStateLoader: HomeCurrentQuotaStateLoader,
    val homeRefreshUseCase: HomeRefreshUseCase,
    val deviceCodeLoginController: DeviceCodeLoginController,
    val deviceCodeLoginControllers: Map<ProviderId, DeviceCodeLoginController>,
    val deviceCodeLoginNotifiers: Map<ProviderId, DeviceCodeLoginNotifier>,
    val deviceCodeLoginNotifier: DeviceCodeLoginNotifier,
    val retentionPreferences: RetentionPreferences,
    val notificationPreferences: NotificationPreferenceStore,
    val primaryQuotaWindowPreferences: PrimaryQuotaWindowPreferenceStore,
    val quotaHistoryClearUseCase: QuotaHistoryClearUseCase,
    val homeTrendHistoryLoader: HomeTrendHistoryLoader,
    val backgroundRefreshStatusReader: SettingsBackgroundRefreshStatusReader,
    val settingsDiagnosticsReader: SettingsDiagnosticsReader,
    val appUpdateChecker: AppUpdateCheckUseCase,
    val appUpdateDownloader: AppUpdateDownloadUseCase,
    val updatePreferenceStore: UpdatePreferenceStore,
    val appUpdateNotifier: AppUpdateNotifier,
    val widgetQuotaStateLoader: WidgetQuotaStateLoader,
    val startupMaintenance: StartupMaintenance,
    val apiKeyLoginUseCase: SessionLoginUseCase,
    val appearancePreferences: AppearancePreferenceStore,
    val initialThemeMode: ThemeMode,
    val currencyPreferences: CurrencyPreferencesDataStore,
    val exchangeRateRepository: ExchangeRateRepository,
    private val currentAccountStore: CurrentQuotaRefreshAccountStore,
    val exchangeRateRefresher: ExchangeRateRefresher,
    val notificationWindowChoicesLoader: NotificationWindowChoicesLoader,
) {
    internal var debugFixtureBridge: DebugFixtureBridge? = null
        private set

    lateinit var cursorBrowserPoll: CursorBrowserPoll
        internal set

    suspend fun activeQuotaRefreshAccounts(): List<ProviderAccount> =
        currentAccountStore.activeAccounts()

    private val multiAccountRefreshRunner = MultiAccountRefreshRunner(
        refreshCoordinator = refreshCoordinator,
        exchangeRateRefresher = exchangeRateRefresher,
    )

    val accountRefreshAllUseCase: AccountRefreshAllUseCase = AccountRefreshAllUseCase {
        multiAccountRefreshRunner.refresh(
            accounts = currentAccountStore.manuallyRefreshableAccounts(),
            trigger = RefreshTrigger.Manual,
        )
    }

    val homeProviderQuotaStatesLoader: HomeProviderQuotaStatesLoader =
        checkNotNull(homeCurrentQuotaStateLoader as? HomeProviderQuotaStatesLoader) {
            "homeCurrentQuotaStateLoader must implement HomeProviderQuotaStatesLoader"
        }

    val homeProviderRefreshUseCase: HomeProviderRefreshUseCase = HomeProviderRefreshCoordinatorUseCase(
        currentAccountStore = currentAccountStore,
        refreshRunner = multiAccountRefreshRunner,
        providerQuotaStatesLoader = homeProviderQuotaStatesLoader,
    )

    lateinit var homeDisplayPreferenceStore: HomeDisplayPreferenceStore
        private set

    private lateinit var republishQuotaSurfaces: suspend () -> Unit

    suspend fun republishCurrentQuotaSurfaces() {
        republishQuotaSurfaces()
    }

    companion object {
        fun create(context: Context): AppContainer {
            val appContext = context.applicationContext
            val database = Room.databaseBuilder(
                appContext,
                QuotaMeterDatabase::class.java,
                QuotaMeterDatabase.DATABASE_NAME,
            ).build()
            val currentAccountPreferences = CurrentAccountPreferences.create(
                file = appContext.preferencesDataStoreFile(PREFERENCES_FILE_NAME),
            )
            val appearancePreferences: AppearancePreferenceStore = LocaleSyncedAppearancePreferenceStore(
                delegate = AppearancePreferences.create(
                    file = appContext.preferencesDataStoreFile(APPEARANCE_PREFERENCES_FILE_NAME),
                ),
                appContext = appContext,
            )
            val initialThemeMode = ThemeMode.SYSTEM
            val retentionPreferences = RetentionPreferences(currentAccountPreferences.dataStore)
            val notificationPreferences = NotificationPreferencesDataStore(currentAccountPreferences.dataStore)
            val primaryQuotaWindowPreferences = PrimaryQuotaWindowPreferences(currentAccountPreferences.dataStore)
            val updatePreferences = UpdatePreferencesDataStore.create(
                file = appContext.preferencesDataStoreFile(UPDATE_PREFERENCES_FILE_NAME),
            )
            val appUpdateNotifier = AndroidAppUpdateNotifier(
                notificationSink = AndroidNotificationSink(appContext),
            )
            val httpClient = ProviderHttpClient()
            val noRetryHttpClient = httpClient.withNoRetry()
            val usageClient = CodexUsageClient(httpClient)
            val sessionStore = FileSecureSessionStore(
                directory = appContext.filesDir.resolve(SESSION_DIRECTORY_NAME),
            )
            val sessionCipher = AndroidKeystoreCodexSessionCipher()
            val payloadCipher: PayloadCipher = AesGcmPayloadCipher(AndroidKeystoreSecretKeyProvider())
            val widgetDeletedAccountStateCleaner = WidgetDeletedAccountStateCleaner(appContext)
            val clock = Clock.systemUTC()
            val currencyPreferences = CurrencyPreferencesDataStore(currentAccountPreferences.dataStore)
            val exchangeRateClient = ExchangeRateClient(httpClient)
            val exchangeRateRepository = ExchangeRateRepository(
                cache = currencyPreferences,
                fetch = { exchangeRateClient.fetchRates(clock.instant()) },
            )
            val defaultAccountDisplayName = appContext.getString(R.string.account_default_display_name)
            val currentQuotaStateFactory = CurrentQuotaStateFactory()
            val widgetQuotaStateRepository = WidgetQuotaStateRepository(
                providerAccountDao = database.providerAccountDao(),
                quotaSnapshotDao = database.quotaSnapshotDao(),
                refreshAttemptDao = database.refreshAttemptDao(),
                currentQuotaStateFactory = currentQuotaStateFactory,
                notificationPreferenceReader = notificationPreferences,
                currencyPreferenceReader = currencyPreferences,
                exchangeRateReader = exchangeRateRepository,
                clock = clock,
            )
            val notificationTargetBoundary = NotificationTargetBoundary()
            val notificationTargetResolver = NotificationAccountTargetResolver(
                notificationPreferenceReader = notificationPreferences,
                providerAccountDao = database.providerAccountDao(),
                currentAccountReader = currentAccountPreferences,
            )
            val currentQuotaStateRepository = CurrentQuotaStateRepository(
                currentAccountReader = currentAccountPreferences,
                providerAccountDao = database.providerAccountDao(),
                quotaSnapshotDao = database.quotaSnapshotDao(),
                refreshAttemptDao = database.refreshAttemptDao(),
                currentQuotaStateFactory = currentQuotaStateFactory,
                primaryQuotaWindowPreferenceReader = primaryQuotaWindowPreferences,
                notificationPreferenceReader = notificationPreferences,
                clock = clock,
                currencyPreferenceReader = currencyPreferences,
                exchangeRateReader = exchangeRateRepository,
                notificationTargetResolver = notificationTargetResolver,
            )
            val accountErrorPolicy = AccountErrorPolicy()

            val codexRefreshProvider = CodexRefreshProvider(
                sessionStore = sessionStore,
                sessionCipher = sessionCipher,
                tokenRefresh = CodexTokenRefresh(CodexTokenRefresher(noRetryHttpClient)::refresh),
                usageFetcher = CodexUsageFetcher(usageClient::fetchUsage),
                clock = clock,
            )
            val deepseekBalanceClient = DeepSeekBalanceClient(httpClient)
            val deepseekRefreshProvider = DeepSeekRefreshProvider(
                client = deepseekBalanceClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val zaiQuotaClient = ZaiQuotaClient(httpClient)
            val zaiRefreshProvider = ZaiRefreshProvider(
                client = zaiQuotaClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val minimaxUsageClient = MiniMaxUsageClient(httpClient)
            val minimaxRefreshProvider = MiniMaxRefreshProvider(
                client = minimaxUsageClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val cursorUsageClient = CursorUsageClient(httpClient)
            val cursorRefreshProvider = CursorRefreshProvider(
                client = cursorUsageClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
                sessionRenewer = CursorSessionRenewer(noRetryHttpClient),
            )
            val kimiQuotaClient = KimiQuotaClient(httpClient)
            val kimiRefreshProvider = KimiRefreshProvider(
                client = kimiQuotaClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val kimiCodeUsageClient = KimiCodeUsageClient(httpClient)
            val kimiCodeRefreshProvider = KimiCodeRefreshProvider(
                client = kimiCodeUsageClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val zaiBalanceClient = ZaiBalanceClient(httpClient)
            val zaiBalanceRefreshProvider = ZaiBalanceRefreshProvider(
                client = zaiBalanceClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val claudeUsageClient = ClaudeUsageClient(httpClient)
            val claudeTokenClient = OAuthTokenClient(
                httpClient = noRetryHttpClient,
                // Anthropic OAuth: console.anthropic.com/v1/oauth/token 404s; exchange via claude.ai (ADR-0004).
                tokenEndpoint = "https://claude.ai/v1/oauth/token",
                clientId = "9d1c250a-e61b-44d9-88ed-5944d1962f5e",
                diagnosticsPrefix = "claude_oauth",
                useJsonBody = true,
                userAgent = "claude-cli/2.1.0 (external, cli)",
            )
            val claudeRefreshProvider = ClaudeRefreshProvider(
                client = claudeUsageClient,
                tokenClient = claudeTokenClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val antigravityQuotaClient = AntigravityQuotaClient(httpClient)
            val antigravityTokenClient = OAuthTokenClient(
                httpClient = noRetryHttpClient,
                tokenEndpoint = "https://oauth2.googleapis.com/token",
                clientId = "1071006060591-tmhssin2h21lcre235vtolojh4g403ep.apps.googleusercontent.com",
                clientSecret = BuildConfig.ANTIGRAVITY_OAUTH_CLIENT_SECRET,
                diagnosticsPrefix = "antigravity_oauth",
            )
            val antigravityRefreshProvider = AntigravityRefreshProvider(
                client = antigravityQuotaClient,
                tokenClient = antigravityTokenClient,
                sessionStore = sessionStore,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val grokSessionCipher = AesGcmGrokSessionCipher(payloadCipher)
            val grokBillingClient = GrokBillingClient(httpClient)
            // xAI rotates refresh tokens per grant; disable connection-failure replay (ADR-0004).
            val grokTokenRefresher = GrokTokenRefresher(httpClient = noRetryHttpClient)
            val grokRefreshProvider = GrokRefreshProvider(
                sessionStore = sessionStore,
                sessionCipher = grokSessionCipher,
                tokenRefresh = GrokTokenRefresh(grokTokenRefresher::refresh),
                billingFetcher = GrokBillingFetcher(grokBillingClient::fetchBilling),
                clock = clock,
            )
            val compositeRefreshProvider = CompositeRefreshProvider(
                providers = mapOf(
                    ProviderId("codex") to codexRefreshProvider,
                    ProviderId("deepseek") to deepseekRefreshProvider,
                    ProviderId("zai") to zaiRefreshProvider,
                    ProviderId("minimax") to minimaxRefreshProvider,
                    ProviderId("cursor") to cursorRefreshProvider,
                    ProviderId("kimi") to kimiRefreshProvider,
                    ProviderId("kimi_code") to kimiCodeRefreshProvider,
                    ProviderId("zai_balance") to zaiBalanceRefreshProvider,
                    ProviderId("claude") to claudeRefreshProvider,
                    ProviderId("antigravity") to antigravityRefreshProvider,
                    ProviderId("grok") to grokRefreshProvider,
                ),
            )
            val deepseekSessionImporter = DeepSeekSessionImporter(
                balanceClient = deepseekBalanceClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val minimaxSessionImporter = MiniMaxSessionImporter(
                usageClient = minimaxUsageClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val zaiSessionImporter = ZaiSessionImporter(
                client = zaiQuotaClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val cursorSessionImporter = CursorSessionImporter(
                usageClient = cursorUsageClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val kimiSessionImporter = KimiSessionImporter(
                client = kimiQuotaClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val kimiCodeSessionImporter = KimiCodeSessionImporter(
                usageClient = kimiCodeUsageClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val zaiBalanceSessionImporter = ZaiBalanceSessionImporter(
                client = zaiBalanceClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val claudeSessionImporter = ClaudeSessionImporter(
                tokenClient = claudeTokenClient,
                client = claudeUsageClient,
                payloadCipher = payloadCipher,
                clock = clock,
            )
            val antigravityUserInfoClient = AntigravityUserInfoClient(httpClient)
            val antigravitySessionImporter = AntigravitySessionImporter(
                tokenClient = antigravityTokenClient,
                client = antigravityQuotaClient,
                payloadCipher = payloadCipher,
                userInfoClient = antigravityUserInfoClient,
                sessionStore = sessionStore,
                existingAccountLookup = ExistingAntigravityAccountLookup { providerId, providerAccountId ->
                    database.providerAccountDao()
                        .getByProviderAccountId(providerId, providerAccountId)
                        ?.takeIf { !it.status.equals(AccountStatus.Deleted.name, ignoreCase = true) }
                        ?.localAccountId
                },
                clock = clock,
            )

            val sharedStateGuard = VersionedStateGuard()
            return fromDatabase(
                appContext = appContext,
                sharedStateGuard = sharedStateGuard,
                database = database,
                currentAccountReader = currentAccountPreferences,
                currentAccountPreferences = currentAccountPreferences,
                retentionPreferences = retentionPreferences,
                notificationPreferences = notificationPreferences,
                primaryQuotaWindowPreferences = primaryQuotaWindowPreferences,
                sessionStore = sessionStore,
                sessionCipher = sessionCipher,
                refreshProvider = compositeRefreshProvider,
                usageClient = usageClient,
                deepseekSessionImporter = deepseekSessionImporter,
                minimaxSessionImporter = minimaxSessionImporter,
                zaiSessionImporter = zaiSessionImporter,
                cursorSessionImporter = cursorSessionImporter,
                kimiSessionImporter = kimiSessionImporter,
                kimiCodeSessionImporter = kimiCodeSessionImporter,
                zaiBalanceSessionImporter = zaiBalanceSessionImporter,
                claudeSessionImporter = claudeSessionImporter,
                antigravitySessionImporter = antigravitySessionImporter,
                deviceCodeLoginNotifier = AndroidDeviceCodeLoginNotifier(
                    notificationSink = AndroidNotificationSink(appContext),
                ),
                grokSessionCipher = grokSessionCipher,
                grokBillingClient = grokBillingClient,
                grokDeviceCodeLoginNotifier = AndroidDeviceCodeLoginNotifier(
                    notificationSink = AndroidNotificationSink(appContext),
                    providerDisplayName = ProviderRegistry.displayNameFor(ProviderRegistry.GROK),
                ),
                currentQuotaStatePublisher = CompositeCurrentQuotaStatePublisher(
                    listOf(
                        WidgetQuotaStateUpdater(
                            context = appContext,
                            notificationPreferenceReader = notificationPreferences,
                            widgetQuotaStateLoader = widgetQuotaStateRepository,
                        ),
                        CurrentQuotaNotificationPublisher(
                            notificationSink = AndroidNotificationSink(appContext),
                            alertStateStore = RoomNotificationAlertStateStore(database.alertStateDao()),
                            optionsReader = AndroidNotificationRequestOptionsReader(
                                context = appContext,
                                notificationPreferenceReader = notificationPreferences,
                            ),
                            alertThresholdsReader = NotificationPreferenceAlertThresholdsReader(
                                notificationPreferenceReader = notificationPreferences,
                            ),
                            alertWindowPreferenceReader = NotificationPreferenceQuotaAlertWindowReader(
                                notificationPreferenceReader = notificationPreferences,
                            ),
                            statusNotificationStateLoader = currentQuotaStateRepository,
                            notificationTargetResolver = notificationTargetResolver,
                            notificationTargetBoundary = notificationTargetBoundary,
                            accountErrorEventReader = AccountErrorEventReader { state ->
                                val account = state.account
                                val consecutiveFailureCount = if (account == null) {
                                    0
                                } else {
                                    database.refreshAttemptDao().countConsecutiveFailuresSinceLatestSuccess(
                                        providerId = account.providerId.value,
                                        localAccountId = account.localAccountId.value,
                                    )
                                }
                                accountErrorPolicy.evaluate(
                                    state = state,
                                    consecutiveFailureCount = consecutiveFailureCount,
                                )
                            },
                            clock = clock,
                            currencyPreferenceReader = currencyPreferences,
                            exchangeRateReader = exchangeRateRepository,
                        ),
                    ),
                ),
                currentQuotaStateRepository = currentQuotaStateRepository,
                accountListRepository = AccountListRepository(
                    providerAccountDao = database.providerAccountDao(),
                    quotaSnapshotDao = database.quotaSnapshotDao(),
                    currentAccountReader = currentAccountPreferences,
                ),
                accountDeletionRepository = AccountDeletionRepository(
                    database = database,
                    secureSessionStore = sessionStore,
                    currentAccountStore = currentAccountPreferences,
                    deletedAccountStateCleaner = widgetDeletedAccountStateCleaner,
                    notificationPreferenceStore = notificationPreferences,
                    stateGuard = sharedStateGuard,
                    notificationTargetBoundary = notificationTargetBoundary,
                ),
                retentionCleanupRepository = RetentionCleanupRepository(database),
                quotaHistoryClearRepository = QuotaHistoryClearRepository(
                    database = database,
                    currentAccountReader = currentAccountPreferences,
                    stateGuard = sharedStateGuard,
                ),
                currentQuotaStateFactory = currentQuotaStateFactory,
                widgetQuotaStateRepository = widgetQuotaStateRepository,
                defaultAccountDisplayName = defaultAccountDisplayName,
                httpClient = httpClient,
                clock = clock,
                appearancePreferences = appearancePreferences,
                initialThemeMode = initialThemeMode,
                currencyPreferences = currencyPreferences,
                exchangeRateRepository = exchangeRateRepository,
                exchangeRateRefresher = ExchangeRateRefresher { exchangeRateRepository.refreshIfStale(clock.instant()) },
                updatePreferences = updatePreferences,
                appUpdateNotifier = appUpdateNotifier,
            )
        }

        private fun fromDatabase(
            appContext: Context,
            sharedStateGuard: VersionedStateGuard,
            database: QuotaMeterDatabase,
            currentAccountReader: CurrentAccountReader,
            currentAccountPreferences: CurrentAccountPreferences,
            retentionPreferences: RetentionPreferences,
            notificationPreferences: NotificationPreferencesDataStore,
            primaryQuotaWindowPreferences: PrimaryQuotaWindowPreferences,
            sessionStore: FileSecureSessionStore,
            sessionCipher: CodexSessionCipher,
            refreshProvider: RefreshProvider,
            usageClient: CodexUsageClient,
            deepseekSessionImporter: DeepSeekSessionImporter,
            minimaxSessionImporter: MiniMaxSessionImporter,
            zaiSessionImporter: ZaiSessionImporter,
            cursorSessionImporter: CursorSessionImporter,
            kimiSessionImporter: KimiSessionImporter,
            kimiCodeSessionImporter: KimiCodeSessionImporter,
            zaiBalanceSessionImporter: ZaiBalanceSessionImporter,
            claudeSessionImporter: ClaudeSessionImporter,
            antigravitySessionImporter: AntigravitySessionImporter,
            deviceCodeLoginNotifier: DeviceCodeLoginNotifier,
            grokSessionCipher: GrokSessionCipher,
            grokBillingClient: GrokBillingClient,
            grokDeviceCodeLoginNotifier: DeviceCodeLoginNotifier,
            currentQuotaStatePublisher: CurrentQuotaStatePublisher,
            currentQuotaStateRepository: CurrentQuotaStateRepository,
            accountListRepository: AccountListRepository,
            accountDeletionRepository: AccountDeletionRepository,
            retentionCleanupRepository: RetentionCleanupRepository,
            quotaHistoryClearRepository: QuotaHistoryClearRepository,
            currentQuotaStateFactory: CurrentQuotaStateFactory,
            widgetQuotaStateRepository: WidgetQuotaStateRepository,
            defaultAccountDisplayName: String,
            httpClient: ProviderHttpClient,
            clock: Clock,
            appearancePreferences: AppearancePreferenceStore,
            initialThemeMode: ThemeMode,
            currencyPreferences: CurrencyPreferencesDataStore,
            exchangeRateRepository: ExchangeRateRepository,
            exchangeRateRefresher: ExchangeRateRefresher,
            updatePreferences: UpdatePreferenceStore,
            appUpdateNotifier: AppUpdateNotifier,
        ): AppContainer {
            val notificationTargetBoundary = accountDeletionRepository.notificationTargetBoundary
            val sessionImporter = CodexSessionImporter(
                usageClient = CodexSessionImporter.UsageClient(usageClient::fetchUsage),
                mapper = CodexUsageMapper(),
                importPersistence = RoomCodexSessionImportPersistence(
                    database = database,
                    sessionStore = sessionStore,
                    currentAccountStore = currentAccountPreferences,
                    stateGuard = sharedStateGuard,
                    notificationTargetBoundary = notificationTargetBoundary,
                ),
                sessionEnvelopeFactory = CodexSessionEnvelopeFactory(sessionCipher),
                localAccountIdProvider = CodexSessionImporter.LocalAccountIdProvider {
                    LocalAccountId("codex-${UUID.randomUUID()}")
                },
                defaultDisplayName = defaultAccountDisplayName,
                clock = clock,
            )
            val grokSessionImportPersistence = RoomCodexSessionImportPersistence(
                database = database,
                sessionStore = sessionStore,
                currentAccountStore = currentAccountPreferences,
                stateGuard = sharedStateGuard,
                notificationTargetBoundary = notificationTargetBoundary,
            )
            val grokSessionImporter = GrokSessionImporter(
                billingClient = GrokSessionImporter.BillingClient(grokBillingClient::fetchBilling),
                importPersistence = GrokSessionImporter.ImportPersistence {
                        account,
                        envelope,
                        snapshot,
                        allowNewRow,
                        expectedLocalAccountId,
                    ->
                    val committed = grokSessionImportPersistence.save(
                        account,
                        envelope,
                        snapshot,
                        allowNewRow,
                        expectedLocalAccountId,
                    )
                    GrokSessionImporter.CommittedImport(
                        account = committed.account,
                        sessionEnvelope = committed.sessionEnvelope,
                        snapshot = committed.snapshot,
                    )
                },
                sessionEnvelopeFactory = GrokSessionEnvelopeFactory(grokSessionCipher),
                localAccountIdProvider = GrokSessionImporter.LocalAccountIdProvider {
                    LocalAccountId("grok-${UUID.randomUUID()}")
                },
                defaultDisplayName = defaultAccountDisplayName,
                clock = clock,
            )
            val sessionImportRouter = SessionImportRouter(
                importers = mapOf(
                    ProviderId("codex") to sessionImporter,
                    ProviderId("deepseek") to deepseekSessionImporter,
                    ProviderId("zai") to zaiSessionImporter,
                    ProviderId("minimax") to minimaxSessionImporter,
                    ProviderId("cursor") to cursorSessionImporter,
                    ProviderId("kimi") to kimiSessionImporter,
                    ProviderId("kimi_code") to kimiCodeSessionImporter,
                    ProviderId("zai_balance") to zaiBalanceSessionImporter,
                    ProviderId("claude") to claudeSessionImporter,
                    ProviderId("antigravity") to antigravitySessionImporter,
                    ProviderId("grok") to grokSessionImporter,
                ),
            )
            val sessionLoginUseCase = SessionLoginUseCase(
                importRouter = sessionImportRouter,
                database = database,
                accountDao = database.providerAccountDao(),
                snapshotDao = database.quotaSnapshotDao(),
                currentAccountStore = currentAccountPreferences,
                stateGuard = sharedStateGuard,
                clock = clock,
                notificationTargetBoundary = notificationTargetBoundary,
                secureSessionStore = sessionStore,
            )
            val codexDeviceCodeClient = CodexDeviceCodeClient(httpClient)
            val codexDeviceCodeLoginUseCase = CodexDeviceCodeLoginUseCase(
                deviceCodeClient = object : CodexDeviceCodeLoginUseCase.DeviceCodeClient {
                    override suspend fun requestDeviceCode() =
                        codexDeviceCodeClient.requestDeviceCode()

                    override suspend fun pollAuthorization(challenge: DeviceCodeChallenge) =
                        codexDeviceCodeClient.pollAuthorization(challenge)
                },
                tokenExchanger = CodexDeviceCodeLoginUseCase.TokenExchanger(
                    CodexOAuthTokenExchanger(httpClient.withNoRetry())::exchange,
                ),
                sessionImporter = object : CodexDeviceCodeLoginUseCase.SessionImporter {
                    override suspend fun prepareDeviceCodeSession(
                        session: CodexSessionPayload,
                    ): CodexSessionImporter.PrepareResult =
                        sessionImporter.prepareDeviceCodeSession(session)

                    override suspend fun commitPreparedDeviceCodeSession(
                        preparedImport: CodexSessionImporter.PreparedImport,
                        allowNewRow: Boolean,
                    ): CodexSessionImporter.Result =
                        sessionImporter.commitPreparedDeviceCodeSession(preparedImport, allowNewRow)
                },
                attemptIdProvider = {
                    DeviceCodeLoginAttemptId("device-${UUID.randomUUID()}")
                },
                clock = clock,
            )
            val grokOAuthDiscoveryClient = GrokOAuthDiscoveryClient(httpClient)
            val grokDeviceCodeClient = GrokDeviceCodeClient(httpClient)
            val grokDeviceCodeLoginController = GrokDeviceCodeLoginController(
                discoveryClient = GrokDeviceCodeLoginController.DiscoveryClient(
                    grokOAuthDiscoveryClient::fetchEndpoints,
                ),
                deviceCodeClient = object : GrokDeviceCodeLoginController.DeviceCodeClient {
                    override suspend fun requestDeviceCode(deviceAuthorizationEndpointUrl: String) =
                        grokDeviceCodeClient.requestDeviceCode(deviceAuthorizationEndpointUrl)

                    override suspend fun awaitAuthorization(
                        challenge: GrokDeviceCodeChallenge,
                        tokenEndpointUrl: String,
                    ) = grokDeviceCodeClient.awaitAuthorization(challenge, tokenEndpointUrl)
                },
                sessionImporter = object : GrokDeviceCodeLoginController.SessionImporter {
                    override suspend fun prepareDeviceCodeSession(
                        oauthToken: GrokOAuthToken,
                        identity: GrokLoginIdentity,
                        tokenEndpoint: String?,
                    ): GrokSessionImporter.PreparedImport =
                        grokSessionImporter.prepareDeviceCodeSession(oauthToken, identity, tokenEndpoint)

                    override suspend fun validatePreparedDeviceCodeSession(
                        preparedImport: GrokSessionImporter.PreparedImport,
                    ): GrokSessionImporter.PreparedImport =
                        grokSessionImporter.validatePreparedDeviceCodeSession(preparedImport)

                    override suspend fun commitPreparedDeviceCodeSession(
                        preparedImport: GrokSessionImporter.PreparedImport,
                        allowNewRow: Boolean,
                    ): GrokSessionImporter.Result =
                        grokSessionImporter.commitPreparedDeviceCodeSession(preparedImport, allowNewRow)
                },
                attemptIdProvider = {
                    GrokDeviceCodeLoginAttemptId("device-${UUID.randomUUID()}")
                },
                clock = clock,
                onSaved = { saved ->
                    sharedStateGuard.commitSerialized {
                        currentQuotaStatePublisher.publish(
                            currentQuotaStateFactory.create(
                                account = saved.account,
                                latestSnapshot = saved.snapshot,
                                latestAttempt = null,
                                now = clock.instant(),
                                primaryWindowId = primaryQuotaWindowPreferences.primaryQuotaWindowId(),
                            ),
                        )
                    }
                },
            )
            val currentQuotaRefreshAccountStore = CurrentQuotaRefreshAccountStore(
                currentAccountReader = currentAccountReader,
                providerAccountDao = database.providerAccountDao(),
            )
            val notificationOnlyPublisher = CompositeCurrentQuotaStatePublisher(
                (currentQuotaStatePublisher as? CompositeCurrentQuotaStatePublisher)
                    ?.members
                    ?.filterNot { it is WidgetQuotaStateUpdater }
                    ?: listOf(currentQuotaStatePublisher),
            )
            val refreshCoordinator = RefreshCoordinator(
                provider = refreshProvider,
                snapshotStore = RoomQuotaSnapshotStore(database.quotaSnapshotDao()),
                attemptStore = RoomRefreshAttemptStore(database.refreshAttemptDao()),
                accountStatusStore = RoomRefreshAccountStatusStore(
                    providerAccountDao = database.providerAccountDao(),
                    database = database,
                    notificationTargetBoundary = notificationTargetBoundary,
                ),
                attemptIdProvider = AttemptIdProvider {
                    RefreshAttemptId("attempt-${UUID.randomUUID()}")
                },
                currentQuotaStatePublisher = notificationOnlyPublisher,
                primaryQuotaWindowPreferenceReader = primaryQuotaWindowPreferences,
                clock = clock,
                stateGuard = sharedStateGuard,
                selectedAccountReader = SelectedAccountReader {
                    val pinned = notificationPreferences.notificationPreferences()
                        .persistentNotificationAccount
                    val pinnedLive = pinned?.let { sel ->
                        database.providerAccountDao().getById(sel.localAccountId.value)
                            ?.takeIf {
                                it.providerId == sel.providerId.value &&
                                    !it.status.equals(AccountStatus.Deleted.name, ignoreCase = true)
                            }
                    }
                    pinnedLive?.let { LocalAccountId(it.localAccountId) }
                        ?: currentAccountPreferences.currentAccountSelection()?.localAccountId
                },
                perAccountEffectsPublisher = currentQuotaStatePublisher as? PerAccountQuotaEffectPublisher
                    ?: PerAccountQuotaEffectPublisher { },
            )
            val currentAccountStateRepublisher = CurrentAccountQuotaStateRepublisher(
                currentAccountReader = currentAccountPreferences,
                providerAccountDao = database.providerAccountDao(),
                quotaSnapshotDao = database.quotaSnapshotDao(),
                refreshAttemptDao = database.refreshAttemptDao(),
                currentQuotaStatePublisher = currentQuotaStatePublisher,
                currentQuotaStateFactory = currentQuotaStateFactory,
                primaryQuotaWindowPreferenceReader = primaryQuotaWindowPreferences,
                clock = clock,
                stateGuard = sharedStateGuard,
                notificationPreferenceReader = notificationPreferences,
            )
            val postSelectionRefreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val accountMutationRepository = AccountMutationRepository(
                providerAccountDao = database.providerAccountDao(),
                currentAccountStore = currentAccountPreferences,
                accountSelectRefreshRequester = AccountSwitchRefreshRequester { account ->
                    try {
                        refreshCoordinator.refresh(
                            account = account,
                            trigger = RefreshTrigger.AccountSwitch,
                        )
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (_: Exception) {
                    }
                },
                currentAccountStateRepublisher = currentAccountStateRepublisher,
                clock = clock,
                refreshScope = postSelectionRefreshScope,
                stateGuard = sharedStateGuard,
                notificationTargetBoundary = notificationTargetBoundary,
                notificationPreferenceReader = notificationPreferences,
            )
            val homeRefreshUseCase = HomeRefreshCoordinatorUseCase(
                currentAccountStore = currentQuotaRefreshAccountStore,
                refreshRunner = MultiAccountRefreshRunner(
                    refreshCoordinator = refreshCoordinator,
                    exchangeRateRefresher = exchangeRateRefresher,
                ),
                currentQuotaStateLoader = currentQuotaStateRepository,
            )
            val homeTrendHistoryRepository = HomeTrendHistoryRepository(
                currentAccountReader = currentAccountReader,
                providerAccountDao = database.providerAccountDao(),
                quotaSnapshotDao = database.quotaSnapshotDao(),
                clock = clock,
            )
            val backgroundRefreshStatusRepository = SettingsBackgroundRefreshStatusRepository(
                currentAccountReader = currentAccountReader,
                providerAccountDao = database.providerAccountDao(),
                refreshAttemptDao = database.refreshAttemptDao(),
            )
            val deviceCodeLoginController = CodexDeviceCodeLoginController(
                useCase = codexDeviceCodeLoginUseCase,
                onSaved = { saved ->
                    sharedStateGuard.commitSerialized {
                        currentQuotaStatePublisher.publish(
                            currentQuotaStateFactory.create(
                                account = saved.account,
                                latestSnapshot = saved.snapshot,
                                latestAttempt = null,
                                now = clock.instant(),
                                primaryWindowId = primaryQuotaWindowPreferences.primaryQuotaWindowId(),
                            ),
                        )
                    }
                },
            )
            val deviceCodeLoginDiagnosticsReader = deviceCodeLoginController as DeviceCodeLoginDiagnosticsReader
            val settingsDiagnosticsReader = SettingsDiagnosticsRepository(
                context = appContext,
                currentAccountReader = currentAccountReader,
                providerAccountDao = database.providerAccountDao(),
                quotaSnapshotDao = database.quotaSnapshotDao(),
                refreshAttemptDao = database.refreshAttemptDao(),
                sessionStore = sessionStore,
                deviceCodeLoginDiagnosticsReader = deviceCodeLoginDiagnosticsReader,
                notificationPreferenceReader = notificationPreferences,
                retentionPreferenceReader = retentionPreferences,
            )

            return AppContainer(
                refreshCoordinator = refreshCoordinator,
                accountListUseCase = accountListRepository,
                accountDeleteUseCase = RepublishingAccountDeleteUseCase(
                    delegate = AccountDeleteUseCase { providerId, localAccountId ->
                        accountDeletionRepository.deleteAccount(
                            providerId = providerId,
                            localAccountId = localAccountId,
                        )
                    },
                    currentQuotaStateLoader = currentQuotaStateRepository,
                    currentQuotaStatePublisher = currentQuotaStatePublisher,
                    stateGuard = sharedStateGuard,
                ),
                defaultAccountSelectUseCase = accountMutationRepository,
                accountRenameUseCase = accountMutationRepository,
                accountQuotaAlertEvaluationRequester = ImmediateAccountQuotaAlertEvaluationRequester(
                    loadAccountState = currentQuotaStateRepository::loadAccountState,
                    perAccountEffectsPublisher = notificationOnlyPublisher,
                    currentQuotaStatePublisher = currentQuotaStatePublisher,
                    stateGuard = sharedStateGuard,
                ),
                homeCurrentQuotaStateLoader = currentQuotaStateRepository,
                homeRefreshUseCase = homeRefreshUseCase,
                deviceCodeLoginController = deviceCodeLoginController,
                deviceCodeLoginControllers = mapOf(
                    ProviderId("codex") to deviceCodeLoginController,
                    ProviderId("grok") to grokDeviceCodeLoginController,
                ),
                deviceCodeLoginNotifiers = mapOf(
                    ProviderId("codex") to deviceCodeLoginNotifier,
                    ProviderId("grok") to grokDeviceCodeLoginNotifier,
                    ProviderRegistry.ANTIGRAVITY to AndroidDeviceCodeLoginNotifier(
                        notificationSink = AndroidNotificationSink(appContext),
                        providerDisplayName = ProviderRegistry.displayNameFor(ProviderRegistry.ANTIGRAVITY),
                    ),
                ),
                deviceCodeLoginNotifier = deviceCodeLoginNotifier,
                retentionPreferences = retentionPreferences,
                notificationPreferences = RepublishingNotificationPreferenceStore(
                    delegate = notificationPreferences,
                    currentQuotaStateLoader = currentQuotaStateRepository,
                    currentQuotaStatePublisher = currentQuotaStatePublisher,
                    perAccountEffectsPublisher = notificationOnlyPublisher,
                    stateGuard = sharedStateGuard,
                    notificationTargetBoundary = notificationTargetBoundary,
                ),
                primaryQuotaWindowPreferences = primaryQuotaWindowPreferences,
                quotaHistoryClearUseCase = RepublishingQuotaHistoryClearUseCase(
                    delegate = quotaHistoryClearRepository,
                    currentQuotaStateLoader = currentQuotaStateRepository,
                    currentQuotaStatePublisher = currentQuotaStatePublisher,
                    stateGuard = sharedStateGuard,
                ),
                homeTrendHistoryLoader = homeTrendHistoryRepository,
                backgroundRefreshStatusReader = backgroundRefreshStatusRepository,
                settingsDiagnosticsReader = settingsDiagnosticsReader,
                appUpdateChecker = GitHubReleaseAppUpdateChecker(httpClient),
                appUpdateDownloader = AndroidAppUpdateDownloader(appContext),
                updatePreferenceStore = updatePreferences,
                appUpdateNotifier = appUpdateNotifier,
                widgetQuotaStateLoader = widgetQuotaStateRepository,
                startupMaintenance = StartupMaintenance(
                    retentionPreferenceReader = retentionPreferences,
                    retentionCleanup = retentionCleanupRepository,
                    reporter = AndroidStartupMaintenanceReporter,
                    clock = clock,
                ),
                apiKeyLoginUseCase = sessionLoginUseCase,
                appearancePreferences = appearancePreferences,
                initialThemeMode = initialThemeMode,
                currencyPreferences = currencyPreferences,
                exchangeRateRepository = exchangeRateRepository,
                currentAccountStore = currentQuotaRefreshAccountStore,
                exchangeRateRefresher = exchangeRateRefresher,
                notificationWindowChoicesLoader = DefaultNotificationWindowChoicesLoader(
                    currentAccountReader = currentAccountReader,
                    quotaSnapshotDao = database.quotaSnapshotDao(),
                ),
            ).apply {
                cursorBrowserPoll = createDefaultCursorBrowserPoll(httpClient)
                homeDisplayPreferenceStore = HomeDisplayPreferencesDataStore(currentAccountPreferences.dataStore)
                republishQuotaSurfaces = {
                    sharedStateGuard.commitSerialized {
                        currentQuotaStatePublisher.publish(currentQuotaStateRepository.loadCurrentState())
                    }
                }
                if (BuildConfig.DEBUG) {
                    debugFixtureBridge = DebugFixtureBridge(
                        database = database,
                        sessionStore = sessionStore,
                        currentAccountStore = currentAccountPreferences,
                        clock = clock,
                        stateGuard = sharedStateGuard,
                        deletedAccountStateCleaner = WidgetDeletedAccountStateCleaner(appContext),
                        notificationPreferenceStore = notificationPreferences,
                        republishCurrentState = {
                            currentQuotaStatePublisher.publish(currentQuotaStateRepository.loadCurrentState())
                        },
                    )
                }
            }
        }

        private const val PREFERENCES_FILE_NAME = "quotameter.preferences_pb"
        private const val APPEARANCE_PREFERENCES_FILE_NAME = "appearance.preferences_pb"
        private const val UPDATE_PREFERENCES_FILE_NAME = "update.preferences_pb"
        private const val SESSION_DIRECTORY_NAME = "sessions"
    }
}

private class CodexSessionEnvelopeFactory(
    private val sessionCipher: CodexSessionCipher,
) : CodexSessionImporter.SessionEnvelopeFactory {
    override fun create(
        payload: CodexSessionPayload,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        now: Instant,
    ): ProviderSessionEnvelope {
        val envelope = ProviderSessionEnvelope(
            providerId = CODEX_PROVIDER_ID.value,
            localAccountId = localAccountId.value,
            providerAccountId = providerAccountId?.value,
            schemaVersion = CODEX_SESSION_SCHEMA_VERSION,
            payloadCiphertext = byteArrayOf(),
            payloadNonce = byteArrayOf(),
            createdAt = now.toString(),
            updatedAt = now.toString(),
        )
        return sessionCipher.encrypt(
            session = payload,
            envelope = envelope,
            updatedAt = now,
        )
    }

    private companion object {
        const val CODEX_SESSION_SCHEMA_VERSION = 1
    }
}

private val CODEX_PROVIDER_ID = ProviderId("codex")
private val GROK_PROVIDER_ID = ProviderId("grok")
private const val GROK_SESSION_SCHEMA_VERSION = 1
private const val GROK_DECRYPT_ERROR_MESSAGE = "Unable to decrypt Grok session."

private class AesGcmGrokSessionCipher(
    private val payloadCipher: PayloadCipher,
) : GrokSessionCipher {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun decrypt(envelope: ProviderSessionEnvelope): Result<GrokSessionPayload> =
        try {
            Result.success(
                json.decodeFromString<GrokSessionPayload>(
                    payloadCipher
                        .decrypt(envelope.payloadCiphertext, envelope.payloadNonce)
                        .decodeToString(),
                ),
            )
        } catch (_: GeneralSecurityException) {
            Result.failure(IllegalStateException(GROK_DECRYPT_ERROR_MESSAGE))
        } catch (_: SerializationException) {
            Result.failure(IllegalStateException(GROK_DECRYPT_ERROR_MESSAGE))
        } catch (_: IllegalArgumentException) {
            Result.failure(IllegalStateException(GROK_DECRYPT_ERROR_MESSAGE))
        }

    override fun encrypt(
        session: GrokSessionPayload,
        envelope: ProviderSessionEnvelope,
        updatedAt: Instant,
    ): ProviderSessionEnvelope {
        val encrypted = payloadCipher.encrypt(
            json.encodeToString(GrokSessionPayload.serializer(), session).encodeToByteArray(),
        )
        return envelope.copy(
            schemaVersion = GROK_SESSION_SCHEMA_VERSION,
            payloadCiphertext = encrypted.ciphertext,
            payloadNonce = encrypted.nonce,
            updatedAt = updatedAt.toString(),
        )
    }
}

private class GrokSessionEnvelopeFactory(
    private val sessionCipher: GrokSessionCipher,
) : GrokSessionImporter.SessionEnvelopeFactory {
    override fun create(
        payload: GrokSessionPayload,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        now: Instant,
    ): ProviderSessionEnvelope {
        val envelope = ProviderSessionEnvelope(
            providerId = GROK_PROVIDER_ID.value,
            localAccountId = localAccountId.value,
            providerAccountId = providerAccountId?.value,
            schemaVersion = GROK_SESSION_SCHEMA_VERSION,
            payloadCiphertext = byteArrayOf(),
            payloadNonce = byteArrayOf(),
            createdAt = now.toString(),
            updatedAt = now.toString(),
        )
        return sessionCipher.encrypt(payload, envelope, now)
    }
}

private fun createDefaultCursorBrowserPoll(httpClient: ProviderHttpClient): CursorBrowserPoll {
    val client = CursorBrowserLoginClient(httpClient)
    return { uuid, verifier ->
        when (val outcome = client.pollOnce(uuid, verifier)) {
            CursorBrowserLoginClient.PollOutcome.Pending -> CursorBrowserPollStatus.Pending
            is CursorBrowserLoginClient.PollOutcome.Approved ->
                CursorBrowserPollStatus.Approved(outcome.sessionToken)
            CursorBrowserLoginClient.PollOutcome.Denied -> CursorBrowserPollStatus.Denied
            CursorBrowserLoginClient.PollOutcome.MalformedToken ->
                CursorBrowserPollStatus.MalformedToken
            CursorBrowserLoginClient.PollOutcome.TransientFailure ->
                CursorBrowserPollStatus.TransientFailure
        }
    }
}
