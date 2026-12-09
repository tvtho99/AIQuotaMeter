package com.kmnexus.quotameter.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.ProviderAuthKind
import com.kmnexus.quotameter.providers.ProviderConfig
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.components.QuotaMeterBackdrop
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTypography

@Composable
fun ProviderSelectionScreen(
    onProviderSelected: (ProviderId) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val providers = ProviderRegistry.all

    Box(modifier = modifier.fillMaxSize()) {
        QuotaMeterBackdrop(modifier = Modifier.fillMaxSize())
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = QuotaMeterSpacing.xl,
                end = QuotaMeterSpacing.xl,
                top = QuotaMeterSpacing.xxl,
                bottom = QuotaMeterSpacing.bottomNavigationClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
        ) {
            item {
                ProviderSelectionHeader(onBack = onBack)
                Spacer(modifier = Modifier.height(QuotaMeterSpacing.sm))
            }
            items(providers, key = { it.providerId.value }) { provider ->
                ProviderListItem(
                    provider = provider,
                    onClick = { onProviderSelected(provider.providerId) },
                )
            }
        }
    }
}

@Composable
private fun ProviderSelectionHeader(onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
        ) {
            Text(
                text = stringResource(R.string.add_provider_title),
                style = QuotaMeterTypography.current.display,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = stringResource(R.string.add_provider_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onBack) {
            Text(text = stringResource(R.string.auth_back))
        }
    }
}

@Composable
internal fun ProviderListItem(
    provider: ProviderConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(QuotaMeterShapes.lg)
            .background(
                Brush.linearGradient(
                    listOf(
                        QuotaMeterTheme.colors.surface,
                        QuotaMeterTheme.colors.surfaceSoft,
                    ),
                ),
            )
            .clickable(onClick = onClick)
            .padding(QuotaMeterSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(QuotaMeterTheme.colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(provider.iconResId),
                contentDescription = null,
                tint = QuotaMeterTheme.colors.primary,
                modifier = Modifier.size(24.dp),
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = provider.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = authTypeLabel(provider.authKind),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Icon(
            painter = painterResource(R.drawable.ic_chevron_down),
            contentDescription = null,
            tint = QuotaMeterTheme.colors.tertiary,
            modifier = Modifier
                .size(20.dp)
                .rotate(-90f),
        )
    }
}

@Composable
private fun authTypeLabel(authKind: ProviderAuthKind): String = stringResource(
    when (authKind) {
        ProviderAuthKind.OAuthWebView -> R.string.auth_method_oauth
        ProviderAuthKind.ApiKeyImport -> R.string.auth_method_api_key
        ProviderAuthKind.CookieAuth -> R.string.auth_method_cookie
        ProviderAuthKind.OAuthPkceLogin -> R.string.auth_method_oauth_pkce
        ProviderAuthKind.DeviceCodeLogin -> R.string.auth_method_device_code
    },
)
