package com.kmnexus.quotameter.widget

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.color.ColorProvider
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as UnitColorProvider
import com.kmnexus.quotameter.MainActivity
import com.kmnexus.quotameter.QuotaMeterApp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.ui.navigation.QuotaMeterLaunchDestination
import com.kmnexus.quotameter.ui.navigation.QuotaMeterRoute
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class QuotaMeterWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(WidgetLayoutVariant.allResponsiveSizes)
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        hydrateInitialStateIfNeeded(context, id)
        provideContent {
            val preferences = currentState<Preferences>()
            val widgetSize = LocalSize.current
            QuotaMeterWidgetContent(
                context = context,
                state = preferences.toWidgetQuotaState(),
                widgetSize = widgetSize,
                layoutVariant = WidgetLayoutVariant.fromSize(widgetSize),
            )
        }
    }

    private suspend fun hydrateInitialStateIfNeeded(context: Context, id: GlanceId) {
        val app = context.applicationContext as? QuotaMeterApp ?: return
        suspendRunCatching {
            val preferences = getAppWidgetState<Preferences>(
                context = context,
                definition = PreferencesGlanceStateDefinition,
                glanceId = id,
            )
            if (!preferences.needsInitialWidgetHydration()) return
            val configuration = preferences.toWidgetQuotaConfiguration()
            val hydrated = withContext(Dispatchers.IO) {
                app.widgetQuotaStateLoader.loadWidgetQuotaState(configuration)
            }
            updateAppWidgetState(context, id) { mutablePrefs ->
                mutablePrefs.writeWidgetQuotaState(hydrated)
            }
        }.onFailure { error ->
            Log.w(WIDGET_TAG, "widget_initial_hydration_failed:${error.javaClass.simpleName}")
        }
    }

    private companion object {
        const val WIDGET_TAG = "QuotaMeterWidget"
    }
}

@Composable
internal fun QuotaMeterWidgetContent(
    context: Context,
    state: WidgetQuotaState,
    widgetSize: DpSize,
    layoutVariant: WidgetLayoutVariant,
) {
    val launchIntent = state.launchIntent(context)
    Box(
        modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(launchIntent)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Image(
            provider = ImageProvider(R.drawable.widget_glass_xml),
            contentDescription = null,
            modifier = GlanceModifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
        )
        Box(
            modifier = GlanceModifier.fillMaxSize().padding(
                start = layoutVariant.horizontalContentPadding(),
                top = layoutVariant.verticalContentPadding(),
                end = layoutVariant.horizontalContentPadding(),
                bottom = layoutVariant.verticalContentPadding(),
            ),
            contentAlignment = Alignment.CenterStart,
        ) {
            when {
                state.isUnconfigured -> UnconfiguredWidgetContent(context, state)
                state.isMultiAccount -> MultiAccountWidgetContent(context, state, widgetSize)
                else -> when (layoutVariant) {
                    WidgetLayoutVariant.ThreeByOne -> ThreeByOneContent(context, state)
                    WidgetLayoutVariant.FourByOne -> FourByOneContent(context, state)
                    WidgetLayoutVariant.ThreeByTwo -> ThreeByTwoContent(context, state)
                    WidgetLayoutVariant.FourByTwo -> FourByTwoContent(context, state)
                }
            }
        }
    }
}

private fun WidgetQuotaState.displayedFields(variant: WidgetLayoutVariant): List<WidgetField> =
    fields.take(variant.fieldCapacity)

@Composable
private fun MultiAccountWidgetContent(
    context: Context,
    state: WidgetQuotaState,
    widgetSize: DpSize,
) {
    val spec = MultiAccountLayoutSpec.fromSize(widgetSize)
    val visibleRows = state.accounts.take(spec.maxVisibleRows)
    val hiddenCount = spec.hiddenAccountCount(state.accounts.size)

    Column(
        modifier = GlanceModifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        visibleRows.forEachIndexed { index, row ->
            // Keep each divider inside its row container so 6 rows never exceed Glance's 10-child Column limit.
            Column(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                if (index > 0) {
                    Box(
                        modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 6.dp),
                    ) {
                        Box(
                            modifier = GlanceModifier.fillMaxWidth().height(1.dp).background(WidgetDividerSoftProvider),
                        ) {}
                    }
                }
                MultiAccountRow(
                    context = context,
                    row = row,
                    showResetTime = spec.showResetTime,
                    overflowBadge = if (spec.maxVisibleRows == 1 && hiddenCount > 0) {
                        context.getString(R.string.widget_multi_account_more_format, hiddenCount)
                    } else {
                        null
                    },
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                )
            }
        }
        if (spec.maxVisibleRows > 1 && hiddenCount > 0) {
            Box(
                modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(
                    text = context.getString(R.string.widget_multi_account_more_format, hiddenCount),
                    style = TextStyle(
                        color = WidgetMutedTextProvider,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MultiAccountRow(
    context: Context,
    row: WidgetAccountRow,
    showResetTime: Boolean,
    overflowBadge: String?,
    modifier: GlanceModifier,
) {
    val statusGlow = WidgetStatusGlowRenderer.render(context, row.tone)
    val field = row.field
    val statusText = context.getString(statusLabelResId(row.status, row.tone))
    val resetText = if (showResetTime) field?.compactResetTime(context) else null
    val subtitle = if (resetText != null) {
        context.getString(R.string.widget_provider_status_line_format, statusText, resetText)
    } else {
        statusText
    }
    Row(
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(statusGlow),
            contentDescription = null,
            modifier = GlanceModifier.width(7.dp).height(30.dp),
            contentScale = ContentScale.FillBounds,
        )
        Spacer(GlanceModifier.width(6.dp))
        row.providerIconRes?.let { iconRes ->
            Image(
                provider = ImageProvider(iconRes),
                contentDescription = null,
                modifier = GlanceModifier.width(16.dp).height(16.dp),
                colorFilter = ColorFilter.tint(WidgetTextProvider),
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        MultiAccountRowText(
            title = row.accountName ?: row.providerName,
            subtitle = subtitle,
            tone = row.tone,
            modifier = GlanceModifier.defaultWeight(),
        )
        Spacer(GlanceModifier.width(6.dp))
        MultiAccountRowValue(context, field, row.tone, overflowBadge)
    }
}

@Composable
private fun MultiAccountRowText(
    title: String,
    subtitle: String,
    tone: WidgetQuotaTone,
    modifier: GlanceModifier,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = TextStyle(color = WidgetTextProvider, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        Text(
            text = subtitle,
            style = TextStyle(
                color = tone.statusAccentProvider(),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun MultiAccountRowValue(
    context: Context,
    field: WidgetField?,
    rowTone: WidgetQuotaTone,
    overflowBadge: String?,
) {
    Text(
        text = field?.valueText(context) ?: context.getString(R.string.widget_percent_unavailable),
        style = TextStyle(
            color = (field?.tone ?: rowTone).percentProvider(),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        ),
        maxLines = 1,
    )
    if (overflowBadge != null) {
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = overflowBadge,
            style = TextStyle(
                color = WidgetMutedTextProvider,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun ThreeByOneContent(context: Context, state: WidgetQuotaState) {
    val statusGlow = WidgetStatusGlowRenderer.render(context, state.tone)
    val field = state.displayedFields(WidgetLayoutVariant.ThreeByOne).firstOrNull()
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(statusGlow),
            contentDescription = null,
            modifier = GlanceModifier.width(9.dp).height(44.dp),
            contentScale = ContentScale.FillBounds,
        )
        Spacer(GlanceModifier.width(9.dp))
        WidgetBrandIcon(state, sizeDp = 18)
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = state.accountName ?: state.providerName,
                style = TextStyle(color = WidgetTextProvider, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            Text(
                text = state.headerStatusResetLine(context, field),
                modifier = GlanceModifier.padding(top = 2.dp),
                style = TextStyle(color = WidgetMutedTextProvider, fontSize = 10.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.width(10.dp))
        if (field == null) {
            EmptyFieldsHint(context, modifier = GlanceModifier.padding(end = 6.dp))
        } else {
            FieldValueColumn(
                context, field, valueSizeSp = 30, alignment = Alignment.Horizontal.End,
                modifier = GlanceModifier.padding(end = 10.dp),
            )
        }
    }
}

@Composable
private fun FourByOneContent(context: Context, state: WidgetQuotaState) {
    val fields = state.displayedFields(WidgetLayoutVariant.FourByOne)
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        WidgetHeaderRow(context, state)
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            FieldCellOrHint(context, fields.getOrNull(0))
            Spacer(GlanceModifier.width(8.dp))
            VerticalDivider()
            Spacer(GlanceModifier.width(8.dp))
            FieldCellOrHint(context, fields.getOrNull(1))
        }
    }
}

@Composable
private fun ThreeByTwoContent(context: Context, state: WidgetQuotaState) {
    val fields = state.displayedFields(WidgetLayoutVariant.ThreeByTwo)
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            QuadrantHeader(context, state, GlanceModifier.defaultWeight())
            SoftColumnDivider()
            GridFieldCell(context, fields.getOrNull(0), GlanceModifier.defaultWeight(), stacked = true)
        }
        SoftRowDivider()
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            GridFieldCell(context, fields.getOrNull(1), GlanceModifier.defaultWeight(), stacked = true)
            SoftColumnDivider()
            GridFieldCell(context, fields.getOrNull(2), GlanceModifier.defaultWeight(), stacked = true)
        }
    }
}

@Composable
private fun FourByTwoContent(context: Context, state: WidgetQuotaState) {
    val fields = state.displayedFields(WidgetLayoutVariant.FourByTwo)
    Column(modifier = GlanceModifier.fillMaxSize()) {
        WidgetHeaderRow(context, state, GlanceModifier.padding(horizontal = 8.dp).padding(top = 6.dp))
        Spacer(GlanceModifier.height(6.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            GridFieldCell(context, fields.getOrNull(0), GlanceModifier.defaultWeight())
            SoftColumnDivider()
            GridFieldCell(context, fields.getOrNull(1), GlanceModifier.defaultWeight())
        }
        SoftRowDivider()
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            GridFieldCell(context, fields.getOrNull(2), GlanceModifier.defaultWeight())
            SoftColumnDivider()
            GridFieldCell(context, fields.getOrNull(3), GlanceModifier.defaultWeight())
        }
    }
}

@Composable
private fun SoftColumnDivider() {
    Box(
        modifier = GlanceModifier.width(1.dp).height(46.dp).background(WidgetDividerSoftProvider),
    ) {}
}

@Composable
private fun SoftRowDivider() {
    Box(modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 28.dp)) {
        Box(
            modifier = GlanceModifier.fillMaxWidth().height(1.dp).background(WidgetDividerSoftProvider),
        ) {}
    }
}

@Composable
private fun WidgetHeaderRow(
    context: Context,
    state: WidgetQuotaState,
    modifier: GlanceModifier = GlanceModifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 6.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        WidgetBrandIcon(state, sizeDp = 18)
        Text(
            text = state.accountName ?: state.providerName,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(color = WidgetTextProvider, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        Text(
            text = state.statusLabel(context),
            style = TextStyle(color = state.tone.statusAccentProvider(), fontSize = 10.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
    }
}

@Composable
private fun QuadrantHeader(context: Context, state: WidgetQuotaState, modifier: GlanceModifier) {
    Box(
        modifier = modifier.fillMaxHeight().padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.Horizontal.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
                WidgetBrandIcon(state, sizeDp = 16)
                Text(
                    text = state.accountName ?: state.providerName,
                    style = TextStyle(color = WidgetTextProvider, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
            Text(
                text = state.statusLabel(context),
                modifier = GlanceModifier.padding(top = 4.dp),
                style = TextStyle(color = state.tone.statusAccentProvider(), fontSize = 10.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GridFieldCell(
    context: Context,
    field: WidgetField?,
    modifier: GlanceModifier,
    stacked: Boolean = false,
) {
    if (field == null) {
        Box(
            modifier = modifier.fillMaxHeight().padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            EmptyFieldsHint(context)
        }
        return
    }
    if (stacked) {
        Box(
            modifier = modifier.fillMaxHeight().padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.Horizontal.CenterHorizontally) {
                Text(
                    text = context.getString(field.titleResId()),
                    style = TextStyle(color = WidgetMutedTextProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
                Text(
                    text = field.valueText(context),
                    modifier = GlanceModifier.padding(top = 2.dp),
                    style = TextStyle(color = field.tone.percentProvider(), fontSize = 30.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Text(
                    text = field.compactResetTime(context).orEmpty(),
                    modifier = GlanceModifier.padding(top = 1.dp),
                    style = TextStyle(color = WidgetMutedTextProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
        return
    }
    Row(
        modifier = modifier.fillMaxHeight().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.defaultWeight(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            Text(
                text = context.getString(field.titleResId()),
                style = TextStyle(color = WidgetMutedTextProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            Text(
                text = field.resetLine(context).orEmpty(),
                modifier = GlanceModifier.padding(top = 1.dp),
                style = TextStyle(color = WidgetMutedTextProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = field.valueText(context),
            style = TextStyle(color = field.tone.percentProvider(), fontSize = 28.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun RowScope.FieldCellOrHint(context: Context, field: WidgetField?) {
    if (field == null) {
        Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) {
            EmptyFieldsHint(context)
        }
        return
    }
    Row(
        modifier = GlanceModifier.defaultWeight(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = context.getString(field.titleResId()),
                style = TextStyle(color = WidgetMutedTextProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            Text(
                text = field.resetLine(context).orEmpty(),
                modifier = GlanceModifier.padding(top = 1.dp),
                style = TextStyle(color = WidgetMutedTextProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = field.valueText(context),
            style = TextStyle(color = field.tone.percentProvider(), fontSize = 28.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun FieldValueColumn(
    context: Context,
    field: WidgetField,
    valueSizeSp: Int,
    alignment: Alignment.Horizontal,
    modifier: GlanceModifier = GlanceModifier,
) {
    Column(modifier = modifier, horizontalAlignment = alignment, verticalAlignment = Alignment.Vertical.CenterVertically) {
        Text(
            text = context.getString(field.titleResId()),
            style = TextStyle(color = WidgetMutedTextProvider, fontSize = 8.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        Text(
            text = field.valueText(context),
            style = TextStyle(color = field.tone.percentProvider(), fontSize = valueSizeSp.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun VerticalDivider() {
    Box(modifier = GlanceModifier.width(1.dp).height(34.dp).background(WidgetDividerProvider)) {}
}

@Composable
private fun EmptyFieldsHint(context: Context, modifier: GlanceModifier = GlanceModifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.Horizontal.CenterHorizontally) {
        Text(
            text = context.getString(R.string.widget_no_more_fields),
            style = TextStyle(color = WidgetMutedTextProvider, fontSize = 8.sp, fontWeight = FontWeight.Medium),
            maxLines = 2,
        )
        Text(
            text = context.getString(R.string.widget_no_more_fields_hint),
            style = TextStyle(color = WidgetPercentMutedProvider, fontSize = 8.sp, fontWeight = FontWeight.Medium),
            maxLines = 2,
        )
    }
}

@Composable
private fun UnconfiguredWidgetContent(context: Context, state: WidgetQuotaState) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        WidgetBrandIcon(state, sizeDp = 22)
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = context.getString(R.string.widget_unconfigured_title),
            style = TextStyle(color = WidgetTextProvider, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = context.getString(
                if (state.hasAccounts) R.string.widget_unconfigured_hint else R.string.widget_no_accounts_hint,
            ),
            style = TextStyle(color = WidgetMutedTextProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        Text(
            text = context.getString(R.string.widget_long_press_to_configure),
            style = TextStyle(color = WidgetPercentMutedProvider, fontSize = 9.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
    }
}

@Composable
private fun WidgetBrandIcon(state: WidgetQuotaState, sizeDp: Int) {
    val iconRes = state.providerIconRes ?: return
    Image(
        provider = ImageProvider(iconRes),
        contentDescription = null,
        modifier = GlanceModifier.width(sizeDp.dp).height(sizeDp.dp),
        colorFilter = ColorFilter.tint(WidgetTextProvider),
    )
    Spacer(modifier = GlanceModifier.width(6.dp))
}

private fun WidgetField.titleResId(): Int =
    com.kmnexus.quotameter.ui.quota.quotaWindowLabelRes(windowId, limitWindowSeconds)

private fun WidgetField.valueText(context: Context): String =
    if (isBalance) {
        com.kmnexus.quotameter.ui.quota.formatProviderBalance(balanceAmount, balanceCurrency)
            ?: context.getString(R.string.widget_percent_unavailable)
    } else {
        percent?.let { context.getString(R.string.widget_percent_format, it) }
            ?: context.getString(R.string.widget_percent_unavailable)
    }

private fun WidgetField.resetLine(context: Context): String? =
    resetAt?.let { context.getString(R.string.widget_reset_at_compact_format, it.formatShortDateTime(context)) }

private fun WidgetField.compactResetTime(context: Context): String? =
    resetAt?.formatShortDateTime(context)

private fun WidgetQuotaState.headerStatusResetLine(context: Context, field: WidgetField?): String {
    val status = context.getString(statusLabelResId())
    val reset = field?.compactResetTime(context)
    return if (reset != null) context.getString(R.string.widget_provider_status_line_format, status, reset) else status
}

private fun WidgetQuotaState.statusLabel(context: Context): String = context.getString(statusLabelResId())

private fun WidgetQuotaState.launchIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        val launchDestination = when (clickTarget) {
            WidgetClickTarget.Home -> QuotaMeterLaunchDestination.Home
            WidgetClickTarget.AddAccount -> QuotaMeterLaunchDestination.AddAccount
        }
        putExtra(QuotaMeterRoute.EXTRA_LAUNCH_DESTINATION, launchDestination.value)
    }

internal fun WidgetQuotaState.statusLabelResId(): Int =
    statusLabelResId(status, tone)

internal fun statusLabelResId(status: WidgetQuotaStatus, tone: WidgetQuotaTone): Int =
    when (status) {
        WidgetQuotaStatus.NoAccount -> R.string.widget_connect_codex
        WidgetQuotaStatus.Fresh -> when (tone) {
            WidgetQuotaTone.Danger -> R.string.home_quota_status_warning
            WidgetQuotaTone.Warning -> R.string.home_quota_status_caution
            WidgetQuotaTone.Success -> R.string.home_quota_status_normal
            WidgetQuotaTone.Neutral -> R.string.home_quota_status_unavailable
        }
        WidgetQuotaStatus.PossiblyStale -> R.string.widget_status_possibly_stale
        WidgetQuotaStatus.Expired -> R.string.widget_status_expired
        WidgetQuotaStatus.AuthRequired -> R.string.widget_status_auth_required
        WidgetQuotaStatus.ErrorWithLastKnownGood -> R.string.widget_status_refresh_failed
        WidgetQuotaStatus.NoData -> R.string.widget_status_no_data
    }

internal fun WidgetQuotaTone.statusAccentProvider(): UnitColorProvider = when (this) {
    WidgetQuotaTone.Neutral -> ColorProvider(day = Color(0xFF0071E3), night = Color(0xFF86C5FF))
    WidgetQuotaTone.Success -> ColorProvider(day = Color(0xFF18A058), night = Color(0xFF5CF2A6))
    WidgetQuotaTone.Warning -> ColorProvider(day = Color(0xFFD97706), night = Color(0xFFFFC85A))
    WidgetQuotaTone.Danger  -> ColorProvider(day = Color(0xFFDC2626), night = Color(0xFFFF6B7A))
}

internal fun WidgetQuotaTone.percentProvider(): UnitColorProvider = when (this) {
    WidgetQuotaTone.Neutral -> WidgetPercentMutedProvider
    WidgetQuotaTone.Success -> WidgetTextProvider
    WidgetQuotaTone.Warning -> ColorProvider(day = Color(0xFFD97706), night = Color(0xFFFFC85A))
    WidgetQuotaTone.Danger  -> ColorProvider(day = Color(0xFFDC2626), night = Color(0xFFFF6B7A))
}

internal fun WidgetQuotaTone.statusGlowColor(): Color =
    when (this) {
        WidgetQuotaTone.Neutral -> WIDGET_ACCENT_GLOW
        WidgetQuotaTone.Success -> WIDGET_SUCCESS_GLOW
        WidgetQuotaTone.Warning -> WIDGET_WARNING_GLOW
        WidgetQuotaTone.Danger -> WIDGET_DANGER_GLOW
    }

internal fun WidgetQuotaTone.statusAccentArgb(): Int = when (this) {
    WidgetQuotaTone.Neutral -> 0xFF86C5FF.toInt()
    WidgetQuotaTone.Success -> 0xFF5CF2A6.toInt()
    WidgetQuotaTone.Warning -> 0xFFFFC85A.toInt()
    WidgetQuotaTone.Danger  -> 0xFFFF6B7A.toInt()
}

internal fun WidgetQuotaTone.statusGlowArgb(): Int =
    statusGlowColor().toArgb()

private fun Instant.formatShortDateTime(context: Context): String {
    val locales = context.resources.configuration.locales
    val locale = if (!locales.isEmpty) locales[0] else Locale.getDefault()
    val pattern = DateFormat.getBestDateTimePattern(locale, "Mdjm")
    return DateTimeFormatter.ofPattern(pattern, locale)
        .withZone(ZoneId.systemDefault())
        .format(this)
}

private fun WidgetLayoutVariant.horizontalContentPadding() = when (this) {
    WidgetLayoutVariant.ThreeByOne -> 16.dp
    WidgetLayoutVariant.FourByOne -> 16.dp
    WidgetLayoutVariant.ThreeByTwo -> 6.dp
    WidgetLayoutVariant.FourByTwo -> 8.dp
}

private fun WidgetLayoutVariant.verticalContentPadding() = when (this) {
    WidgetLayoutVariant.ThreeByOne -> 8.dp
    WidgetLayoutVariant.FourByOne -> 9.dp
    WidgetLayoutVariant.ThreeByTwo -> 8.dp
    WidgetLayoutVariant.FourByTwo -> 8.dp
}

private val WIDGET_ACCENT_GLOW = Color(0x3386C5FF)
private val WIDGET_SUCCESS_GLOW = Color(0x335CF2A6)
private val WIDGET_WARNING_GLOW = Color(0x33FFC85A)
private val WIDGET_DANGER_GLOW = Color(0x33FF6B7A)

private val WidgetTextProvider = ColorProvider(day = Color(0xFF151821), night = Color(0xFFFFFFFF))
private val WidgetMutedTextProvider = ColorProvider(day = Color(0x8C151821), night = Color(0xE6FFFFFF))
private val WidgetPercentMutedProvider = ColorProvider(day = Color(0x99151821), night = Color(0xCCFFFFFF))
private val WidgetDividerProvider = ColorProvider(day = Color(0x556A86B0), night = Color(0x99B9D8FF))
private val WidgetDividerSoftProvider = ColorProvider(day = Color(0x336A86B0), night = Color(0x33B9D8FF))
