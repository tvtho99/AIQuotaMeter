package com.kmnexus.quotameter.ui.auth

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.ProviderConfig
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import kotlinx.coroutines.launch

data class ApiKeyAuthRegion(
    val label: String,
    val apiBaseUrl: String,
)

@Composable
fun ApiKeyAuthScreen(
    providerId: ProviderId,
    onImportApiKey: suspend (apiKey: String, label: String?, apiBaseUrl: String?) -> Result<Unit>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    regions: List<ApiKeyAuthRegion> = emptyList(),
    isRelogin: Boolean = false,
    onSaved: () -> Unit = onBack,
) {
    SecureScreenEffect()
    val config = remember(providerId) {
        ProviderRegistry.all.firstOrNull { it.providerId == providerId }
    }
    if (config == null) {
        LaunchedEffect(providerId) { onBack() }
        AuthScaffold(title = providerId.value, onBack = onBack, modifier = modifier) {}
    } else {
        ApiKeyAuthContent(
            config = config,
            regions = regions,
            isRelogin = isRelogin,
            onImportApiKey = onImportApiKey,
            callbacks = ApiKeyAuthCallbacks(onBack = onBack, onSaved = onSaved),
            modifier = modifier,
        )
    }
}

private class ApiKeyAuthCallbacks(
    val onBack: () -> Unit,
    val onSaved: () -> Unit,
)

private suspend fun executeApiKeyImport(
    context: Context,
    providerDisplayName: String,
    request: suspend () -> Result<Unit>,
): String? =
    suspendRunCatching { request() }.fold(
        onSuccess = { result ->
            if (result.isSuccess) {
                null
            } else {
                mapSafeAuthErrorMessage(
                    context = context,
                    safeKey = result.exceptionOrNull()?.message,
                    fallbackResId = R.string.auth_verification_failed,
                    providerDisplayName = providerDisplayName,
                )
            }
        },
        onFailure = { throwable ->
            mapSafeAuthErrorMessage(
                context = context,
                safeKey = throwable.message,
                fallbackResId = R.string.auth_error_unexpected,
                providerDisplayName = providerDisplayName,
            )
        },
    )

@Composable
private fun ApiKeyAuthContent(
    config: ProviderConfig,
    regions: List<ApiKeyAuthRegion>,
    isRelogin: Boolean,
    onImportApiKey: suspend (apiKey: String, label: String?, apiBaseUrl: String?) -> Result<Unit>,
    callbacks: ApiKeyAuthCallbacks,
    modifier: Modifier = Modifier,
) {
    var apiKey by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var keyVisible by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedRegion by remember(config.providerId) { mutableStateOf(regions.firstOrNull()) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    DisposableEffect(Unit) { onDispose { apiKey = "" } }

    val doImport: () -> Unit = {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isNotEmpty() && !isLoading) {
            isLoading = true
            errorMessage = null
            val effectiveLabel = if (isRelogin) null else label.ifBlank { null }
            scope.launch {
                try {
                    val failure = executeApiKeyImport(context, config.displayName) {
                        onImportApiKey(trimmedKey, effectiveLabel, selectedRegion?.apiBaseUrl)
                    }
                    if (failure == null) { apiKey = ""; callbacks.onSaved() } else { errorMessage = failure }
                } finally {
                    isLoading = false
                }
            }
        }
    }

    val formState = ApiKeyFormState(
        regions, selectedRegion, apiKey, label, keyVisible, isLoading, isRelogin, errorMessage,
    )
    AuthScaffold(title = config.displayName, onBack = callbacks.onBack, modifier = modifier) {
        ApiKeyAuthForm(
            config = config,
            state = formState,
            onRegionSelect = { selectedRegion = it },
            onApiKeyChange = { updated -> apiKey = updated; errorMessage = null },
            onLabelChange = { label = it },
            onToggleVisible = { keyVisible = !keyVisible },
            onSubmit = doImport,
            modifier = Modifier.weight(1f),
        )
    }
}

private data class ApiKeyFormState(
    val regions: List<ApiKeyAuthRegion>,
    val selectedRegion: ApiKeyAuthRegion?,
    val apiKey: String,
    val label: String,
    val keyVisible: Boolean,
    val isLoading: Boolean,
    val isRelogin: Boolean,
    val errorMessage: String?,
)

@Composable
private fun ApiKeyAuthForm(
    config: ProviderConfig,
    state: ApiKeyFormState,
    onRegionSelect: (ApiKeyAuthRegion) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onLabelChange: (String) -> Unit,
    onToggleVisible: () -> Unit = {},
    onSubmit: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = QuotaMeterSpacing.xl)
            .padding(bottom = QuotaMeterSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        ApiKeyHeader(config = config)
        if (state.regions.isNotEmpty()) {
            ApiKeyRegionSelector(
                regions = state.regions,
                selectedRegion = state.selectedRegion,
                enabled = !state.isLoading,
                onSelect = onRegionSelect,
            )
        }
        Spacer(modifier = Modifier.height(QuotaMeterSpacing.xl))
        ApiKeyField(
            value = state.apiKey,
            visible = state.keyVisible,
            enabled = !state.isLoading,
            onValueChange = onApiKeyChange,
            onToggleVisible = onToggleVisible,
            onDone = onSubmit,
        )
        if (!state.isRelogin) {
            ApiKeyLabelField(state.label, !state.isLoading, onLabelChange, onSubmit)
        }
        ApiKeySubmitSection(
            errorMessage = state.errorMessage,
            isLoading = state.isLoading,
            canSubmit = state.apiKey.isNotBlank() && !state.isLoading,
            onSubmit = onSubmit,
        )
    }
}

@Composable
private fun ApiKeyLabelField(
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    Spacer(modifier = Modifier.height(QuotaMeterSpacing.md))
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(R.string.auth_api_key_label_optional)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.md,
        enabled = enabled,
    )
}

@Composable
private fun ApiKeyHeader(config: ProviderConfig) {
    Spacer(modifier = Modifier.height(QuotaMeterSpacing.lg))
    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(CircleShape)
            .background(QuotaMeterTheme.colors.accentSoft),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(id = config.iconResId),
            contentDescription = config.displayName,
            modifier = Modifier.size(44.dp),
            tint = QuotaMeterTheme.colors.primary,
        )
    }
    Spacer(modifier = Modifier.height(QuotaMeterSpacing.md))
    Text(
        text = config.displayName,
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(modifier = Modifier.height(QuotaMeterSpacing.sm))
    Text(
        text = stringResource(R.string.auth_api_key_hint_format, config.displayName),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiKeyRegionSelector(
    regions: List<ApiKeyAuthRegion>,
    selectedRegion: ApiKeyAuthRegion?,
    enabled: Boolean,
    onSelect: (ApiKeyAuthRegion) -> Unit,
) {
    Spacer(modifier = Modifier.height(QuotaMeterSpacing.xl))
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.auth_select_region),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(QuotaMeterSpacing.sm))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        ) {
            regions.forEach { region ->
                RegionChip(
                    region = region,
                    selected = selectedRegion == region,
                    enabled = enabled,
                    onClick = { onSelect(region) },
                )
            }
        }
    }
}

@Composable
private fun ApiKeyField(
    value: String,
    visible: Boolean,
    onValueChange: (String) -> Unit,
    onToggleVisible: () -> Unit,
    onDone: () -> Unit,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(R.string.auth_api_key_field)) },
        placeholder = { Text("sk-…") },
        singleLine = true,
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            TextButton(onClick = onToggleVisible) {
                Text(
                    stringResource(
                        if (visible) R.string.auth_toggle_hide else R.string.auth_toggle_show,
                    ),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.md,
        enabled = enabled,
    )
}

@Composable
private fun ApiKeySubmitSection(
    errorMessage: String?,
    isLoading: Boolean,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
) {
    Spacer(modifier = Modifier.height(QuotaMeterSpacing.lg))
    errorMessage?.let { message ->
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = QuotaMeterSpacing.md),
        )
    }
    Button(
        onClick = onSubmit,
        enabled = canSubmit,
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = QuotaMeterShapes.md,
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            Text(stringResource(R.string.auth_action_verify_save))
        }
    }
}

@Composable
private fun RegionChip(
    region: ApiKeyAuthRegion,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(QuotaMeterShapes.pill)
            .background(if (selected) QuotaMeterTheme.colors.accentSoft else QuotaMeterTheme.colors.surface)
            .border(
                width = 1.dp,
                color = if (selected) QuotaMeterTheme.colors.accent else QuotaMeterTheme.colors.border,
                shape = QuotaMeterShapes.pill,
            )
            .selectable(selected = selected, enabled = enabled, onClick = onClick)
            .padding(horizontal = QuotaMeterSpacing.lg, vertical = QuotaMeterSpacing.sm),
    ) {
        Text(
            text = region.label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) QuotaMeterTheme.colors.accent else MaterialTheme.colorScheme.onSurface,
        )
    }
}
