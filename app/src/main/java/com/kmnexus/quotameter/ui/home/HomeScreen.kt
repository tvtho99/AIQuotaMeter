package com.kmnexus.quotameter.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.data.currency.ExchangeRateReader
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.account.DefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.account.NoopAccountListUseCase
import com.kmnexus.quotameter.domain.account.NoopDefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceReader
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.home.NoopHomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import com.kmnexus.quotameter.ui.components.GlassPullToRefreshIndicator
import com.kmnexus.quotameter.ui.motion.rememberQuotaMeterAnimatorsEnabled
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterTypography
import java.time.Instant

private const val ACCOUNT_SELECTOR_MAX_WIDTH_DP = 160
private const val ACCOUNT_SELECTOR_ICON_DP = 16
private const val ACCOUNT_DROPDOWN_AVATAR_DP = 24
private const val ACCOUNT_DROPDOWN_ICON_DP = 14
private const val REFRESH_ROTATION_DURATION_MILLIS = 900
private const val FULL_ROTATION_DEGREES = 360f

@Composable
fun HomeRoute(
    modifier: Modifier = Modifier,
    currentQuotaStateLoader: HomeCurrentQuotaStateLoader,
    refreshUseCase: HomeRefreshUseCase,
    trendHistoryLoader: HomeTrendHistoryLoader = HomeTrendHistoryLoader { _, _ -> emptyList() },
    notificationPreferenceReader: NotificationPreferenceReader,
    currencyPreferenceReader: CurrencyPreferenceReader,
    exchangeRateReader: ExchangeRateReader,
    accountListUseCase: AccountListUseCase = NoopAccountListUseCase,
    defaultAccountSelectUseCase: DefaultAccountSelectUseCase = NoopDefaultAccountSelectUseCase,
    displayPreferenceStore: HomeDisplayPreferenceStore = NoopHomeDisplayPreferenceStore,
    providerQuotaStatesLoader: HomeProviderQuotaStatesLoader = NoopHomeProviderQuotaStatesLoader,
    providerRefreshUseCase: HomeProviderRefreshUseCase = NoopHomeProviderRefreshUseCase,
    viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            currentQuotaStateLoader = currentQuotaStateLoader,
            refreshUseCase = refreshUseCase,
            trendHistoryLoader = trendHistoryLoader,
            notificationPreferenceReader = notificationPreferenceReader,
            currencyPreferenceReader = currencyPreferenceReader,
            exchangeRateReader = exchangeRateReader,
            accountListUseCase = accountListUseCase,
            defaultAccountSelectUseCase = defaultAccountSelectUseCase,
            displayPreferenceStore = displayPreferenceStore,
            providerQuotaStatesLoader = providerQuotaStatesLoader,
            providerRefreshUseCase = providerRefreshUseCase,
        ),
    ),
    onLoginClick: () -> Unit = {},
    onReloginAccount: (ProviderId, LocalAccountId, String?) -> Unit = { _, _, _ -> onLoginClick() },
) {
    val uiState by viewModel.uiState.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(viewModel) {
        viewModel.loadCurrentState()
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.loadCurrentState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    HomeScreen(
        uiState = uiState,
        modifier = modifier,
        onRefreshClick = viewModel::refreshNow,
        onLoginClick = onLoginClick,
        onAccountSelected = viewModel::selectAccount,
        onDisplayModeSelected = viewModel::selectDisplayMode,
        onProviderSelected = viewModel::selectProvider,
        onReloginAccount = onReloginAccount,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    modifier: Modifier = Modifier,
    onRefreshClick: () -> Unit = {},
    onLoginClick: () -> Unit = {},
    onAccountSelected: (ProviderId, LocalAccountId) -> Unit = { _, _ -> },
    onDisplayModeSelected: (HomeDisplayMode) -> Unit = {},
    onProviderSelected: (ProviderId) -> Unit = {},
    onReloginAccount: (ProviderId, LocalAccountId, String?) -> Unit = { _, _, _ -> onLoginClick() },
    nowProvider: () -> Instant = Instant::now,
) {
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefreshClick,
        modifier = modifier.fillMaxSize(),
        state = pullState,
        indicator = {
            GlassPullToRefreshIndicator(
                isRefreshing = uiState.isRefreshing,
                state = pullState,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        val header: @Composable () -> Unit = {
            HomeHeader(
                uiState = uiState,
                onRefreshClick = onRefreshClick,
            )
            HomeControlBar(
                uiState = uiState,
                onAccountSelected = onAccountSelected,
                onDisplayModeSelected = onDisplayModeSelected,
                onProviderSelected = onProviderSelected,
            )
        }
        val overview = uiState.providerOverview
        if (uiState.displayMode == HomeDisplayMode.ProviderAccounts &&
            uiState.contentStatus != HomeContentStatus.Unauthenticated && overview != null
        ) {
            androidx.compose.runtime.key(overview.providerId) {
                HomeProviderOverviewContent(
                    overview = overview,
                    manualRefreshSuccessCount = uiState.manualRefreshSuccessCount,
                    onReloginAccount = onReloginAccount,
                    nowProvider = nowProvider,
                    header = header,
                )
            }
            return@PullToRefreshBox
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QuotaMeterSpacing.xl, vertical = QuotaMeterSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.lg),
        ) {
            header()
            HomeBodyContent(
                uiState = uiState,
                onLoginClick = onLoginClick,
            )
            Spacer(modifier = Modifier.height(QuotaMeterSpacing.bottomNavigationClearance))
        }
    }
}

@Composable
private fun HomeControlBar(
    uiState: HomeUiState,
    onAccountSelected: (ProviderId, LocalAccountId) -> Unit,
    onDisplayModeSelected: (HomeDisplayMode) -> Unit,
    onProviderSelected: (ProviderId) -> Unit,
) {
    if (uiState.contentStatus == HomeContentStatus.Unauthenticated) return
    val showModeSwitcher = uiState.accountChoices.isNotEmpty() ||
        uiState.providerChoices.isNotEmpty() ||
        uiState.displayMode == HomeDisplayMode.ProviderAccounts
    val showAccountSelector = uiState.displayMode == HomeDisplayMode.SingleAccount &&
        uiState.accountChoices.size > 1
    val showProviderSelector = uiState.displayMode == HomeDisplayMode.ProviderAccounts &&
        uiState.providerChoices.isNotEmpty()
    if (!showModeSwitcher && !showAccountSelector && !showProviderSelector) return

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f)) {
            when {
                showAccountSelector -> HomeAccountSelector(
                    uiState = uiState,
                    onAccountSelected = onAccountSelected,
                )
                showProviderSelector -> HomeProviderSelector(
                    providerChoices = uiState.providerChoices,
                    selectedProviderId = uiState.selectedProviderId,
                    onProviderSelected = onProviderSelected,
                )
            }
        }
        if (showModeSwitcher) {
            HomeDisplayModeSwitcher(
                selectedMode = uiState.displayMode,
                onModeSelected = onDisplayModeSelected,
            )
        }
    }
}

@Composable
private fun HomeBodyContent(
    uiState: HomeUiState,
    onLoginClick: () -> Unit,
) {
    when {
        uiState.contentStatus == HomeContentStatus.Unauthenticated -> {
            HomeActionCard(
                uiState = uiState,
                onLoginClick = onLoginClick,
            )
        }
        uiState.displayMode == HomeDisplayMode.ProviderAccounts -> {
            when {
                uiState.isRefreshing ||
                    uiState.contentStatus == HomeContentStatus.Loading ||
                    uiState.selectedProviderId != null -> HomeLoadingCard(
                    loading = uiState.loading ?: HomeLoadingUi(
                        titleResId = R.string.home_loading_card_title,
                        descriptionResId = R.string.home_state_loading_description,
                    ),
                )
                else -> HomeProviderEmptyCard()
            }
        }
        else -> {
            HomeSingleAccountContent(
                uiState = uiState,
                onLoginClick = onLoginClick,
            )
        }
    }
}

@Composable
private fun HomeSingleAccountContent(
    uiState: HomeUiState,
    onLoginClick: () -> Unit,
) {
    HomeHeroGlassLayer(uiState = uiState)
    if (uiState.quotaCards.isNotEmpty()) {
        HomeQuotaCards(quotaCards = uiState.quotaCards)
        HomeTrendCard(trend = uiState.trend)
    } else {
        uiState.loading?.let { loading ->
            HomeLoadingCard(loading = loading)
        }
    }
    HomeRefreshCard(uiState = uiState)
    if (uiState.primaryAction != null || uiState.secondaryAction != null) {
        HomeActionCard(
            uiState = uiState,
            onLoginClick = onLoginClick,
        )
    }
}

@Composable
private fun HomeHeader(
    uiState: HomeUiState,
    onRefreshClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
            ) {
                Text(
                    text = stringResource(uiState.titleResId),
                    style = QuotaMeterTypography.current.display,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(uiState.headerStatusDescriptionResId),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (uiState.contentStatus != HomeContentStatus.Unauthenticated) {
                HomeRefreshIconButton(
                    isRefreshing = uiState.isRefreshing,
                    onRefreshClick = onRefreshClick,
                )
            }
        }
    }
}

@Composable
private fun HomeAccountSelector(
    uiState: HomeUiState,
    onAccountSelected: (ProviderId, LocalAccountId) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedId = uiState.account?.localAccountId
    Box {
        Row(
            modifier = Modifier
                .clip(QuotaMeterShapes.pill)
                .background(QuotaMeterTheme.colors.surface)
                .border(1.dp, QuotaMeterTheme.colors.border, QuotaMeterShapes.pill)
                .clickable { expanded = true }
                .padding(
                    horizontal = QuotaMeterSpacing.md,
                    vertical = QuotaMeterSpacing.sm,
                ),
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = uiState.account?.displayName
                    ?: stringResource(R.string.home_account_selector_placeholder),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = ACCOUNT_SELECTOR_MAX_WIDTH_DP.dp),
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_down),
                contentDescription = stringResource(R.string.home_account_selector),
                tint = QuotaMeterTheme.colors.accent,
                modifier = Modifier.size(ACCOUNT_SELECTOR_ICON_DP.dp),
            )
        }
        HomeAccountDropdownMenu(
            expanded = expanded,
            choices = uiState.accountChoices,
            selectedId = selectedId,
            onDismiss = { expanded = false },
            onSelected = { providerId, localAccountId ->
                expanded = false
                onAccountSelected(providerId, localAccountId)
            },
        )
    }
}

@Composable
private fun HomeAccountDropdownMenu(
    expanded: Boolean,
    choices: List<HomeAccountChoiceUi>,
    selectedId: LocalAccountId?,
    onDismiss: () -> Unit,
    onSelected: (ProviderId, LocalAccountId) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        choices.forEach { choice ->
            val selected = choice.localAccountId == selectedId
            DropdownMenuItem(
                text = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HomeAccountAvatarBadge(
                            providerIconResId = choice.providerIconResId,
                            avatarInitial = choice.avatarInitial,
                            avatarColorKey = choice.avatarColorKey,
                            size = ACCOUNT_DROPDOWN_AVATAR_DP.dp,
                            iconSize = ACCOUNT_DROPDOWN_ICON_DP.dp,
                            initialStyle = MaterialTheme.typography.labelSmall,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = choice.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (selected) {
                            Icon(
                                painter = painterResource(R.drawable.ic_action_done),
                                contentDescription = null,
                                tint = QuotaMeterTheme.colors.accent,
                                modifier = Modifier.size(ACCOUNT_SELECTOR_ICON_DP.dp),
                            )
                        }
                    }
                },
                onClick = {
                    if (selected) onDismiss() else onSelected(choice.providerId, choice.localAccountId)
                },
            )
        }
    }
}

@Composable
private fun HomeRefreshIconButton(
    isRefreshing: Boolean,
    onRefreshClick: () -> Unit,
) {
    val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
    val rotation = if (isRefreshing && animatorsEnabled) {
        val transition = rememberInfiniteTransition(label = "home_refresh_icon")
        val animatedRotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = FULL_ROTATION_DEGREES,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = REFRESH_ROTATION_DURATION_MILLIS, easing = LinearEasing),
            ),
            label = "home_refresh_icon_rotation",
        )
        animatedRotation
    } else {
        0f
    }
    IconButton(
        onClick = onRefreshClick,
        enabled = !isRefreshing,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_action_refresh),
            contentDescription = stringResource(R.string.home_refresh),
            tint = QuotaMeterTheme.colors.accent,
            modifier = Modifier.graphicsLayer {
                rotationZ = if (isRefreshing) rotation else 0f
            },
        )
    }
}
