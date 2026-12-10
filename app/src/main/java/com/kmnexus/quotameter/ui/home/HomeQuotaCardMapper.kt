package com.kmnexus.quotameter.ui.home

import androidx.annotation.StringRes
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.quota.Credits
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStatus
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.domain.settings.NotificationPreferences
import com.kmnexus.quotameter.ui.quota.quotaWindowLabelRes

internal fun CurrentQuotaStatus.toHomeContentStatus(): HomeContentStatus =
    when (this) {
        CurrentQuotaStatus.Unauthenticated -> HomeContentStatus.Unauthenticated
        CurrentQuotaStatus.Loading -> HomeContentStatus.Loading
        CurrentQuotaStatus.Fresh -> HomeContentStatus.Fresh
        CurrentQuotaStatus.PossiblyStale -> HomeContentStatus.PossiblyStale
        CurrentQuotaStatus.Expired -> HomeContentStatus.Expired
        CurrentQuotaStatus.AuthRequired -> HomeContentStatus.AuthRequired
        CurrentQuotaStatus.ErrorWithLastKnownGood -> HomeContentStatus.ErrorWithLastKnownGood
        CurrentQuotaStatus.NoData -> HomeContentStatus.NoData
    }

@StringRes
internal fun HomeContentStatus.toStatusTitleResId(): Int =
    when (this) {
        HomeContentStatus.Unauthenticated -> R.string.home_state_unauthenticated_title
        HomeContentStatus.Loading -> R.string.home_state_loading_title
        HomeContentStatus.Fresh -> R.string.home_state_fresh_title
        HomeContentStatus.PossiblyStale -> R.string.home_state_possibly_stale_title
        HomeContentStatus.Expired -> R.string.home_state_expired_title
        HomeContentStatus.AuthRequired -> R.string.home_state_auth_required_title
        HomeContentStatus.ErrorWithLastKnownGood -> R.string.home_state_error_lkg_title
        HomeContentStatus.NoData -> R.string.home_state_no_data_title
    }

@StringRes
internal fun HomeContentStatus.toStatusDescriptionResId(): Int =
    when (this) {
        HomeContentStatus.Unauthenticated -> R.string.home_state_unauthenticated_description
        HomeContentStatus.Loading -> R.string.home_state_loading_description
        HomeContentStatus.Fresh -> R.string.home_state_fresh_description
        HomeContentStatus.PossiblyStale -> R.string.home_state_possibly_stale_description
        HomeContentStatus.Expired -> R.string.home_state_expired_description
        HomeContentStatus.AuthRequired -> R.string.home_state_auth_required_description
        HomeContentStatus.ErrorWithLastKnownGood -> R.string.home_state_error_lkg_description
        HomeContentStatus.NoData -> R.string.home_state_no_data_description
    }

internal fun QuotaWindow.toHomeQuotaCard(
    notificationPreferences: NotificationPreferences,
): HomeQuotaCardUi {
    val quotaStatus = toHomeQuotaStatus(notificationPreferences)
    val (tone, statusLabelResId) = quotaStatus.toToneAndLabel()
    return HomeQuotaCardUi(
        windowId = windowId.value,
        titleResId = quotaWindowLabelRes(windowId.value, limitWindowSeconds),
        displayKind = displayKind,
        usedPercent = usedPercent,
        balanceAmount = balanceAmount,
        balanceCurrency = balanceCurrency,
        usedCount = usedCount,
        limitCount = limitCount,
        subLabel = subLabel,
        isPrimary = isPrimaryCandidate,
        resetAt = resetAt,
        status = quotaStatus,
        tone = tone,
        statusLabelResId = statusLabelResId,
        originalBalanceAmount = originalBalanceAmount,
        originalBalanceCurrency = originalBalanceCurrency,
        grantedBalance = grantedBalance,
        toppedUpBalance = toppedUpBalance,
    )
}

internal fun QuotaWindow.toHomeQuotaStatus(
    notificationPreferences: NotificationPreferences,
): HomeQuotaStatus =
    when {
        !availability.isPresentable -> HomeQuotaStatus.Unavailable
        displayKind == QuotaWindowDisplayKind.Balance -> balanceQuotaStatus(notificationPreferences)
        else -> percentQuotaStatus(notificationPreferences)
    }

private fun QuotaWindow.balanceQuotaStatus(
    notificationPreferences: NotificationPreferences,
): HomeQuotaStatus {
    val amount = balanceAmount?.toDoubleOrNull()?.takeIf { it.isFinite() }
    return when {
        amount == null -> HomeQuotaStatus.Unavailable
        availability == QuotaWindowAvailability.Depleted -> HomeQuotaStatus.Exhausted
        amount <= 0.0 -> HomeQuotaStatus.Exhausted
        amount <= notificationPreferences.balanceWarningThreshold -> HomeQuotaStatus.Warning
        amount <= notificationPreferences.balanceCautionThreshold -> HomeQuotaStatus.Caution
        else -> HomeQuotaStatus.Normal
    }
}

private fun QuotaWindow.percentQuotaStatus(
    notificationPreferences: NotificationPreferences,
): HomeQuotaStatus {
    val percent = displayPercent
    return when {
        percent == null -> HomeQuotaStatus.Unavailable
        availability == QuotaWindowAvailability.Depleted -> HomeQuotaStatus.Exhausted
        percent <= notificationPreferences.limitThreshold -> HomeQuotaStatus.Exhausted
        percent <= notificationPreferences.warningThreshold -> HomeQuotaStatus.Warning
        percent <= notificationPreferences.cautionThreshold -> HomeQuotaStatus.Caution
        else -> HomeQuotaStatus.Normal
    }
}

internal fun Credits?.toHomeCreditsUi(): HomeCreditsUi =
    when {
        this == null || !hasCredits -> HomeCreditsUi.Unavailable
        unlimited -> HomeCreditsUi.Unlimited
        balance != null -> HomeCreditsUi.Balance(balance)
        else -> HomeCreditsUi.Unavailable
    }

private fun HomeQuotaStatus.toToneAndLabel(): Pair<HomeStatusTone, Int> =
    when (this) {
        HomeQuotaStatus.Normal -> HomeStatusTone.Success to R.string.home_quota_status_normal
        HomeQuotaStatus.Caution -> HomeStatusTone.Warning to R.string.home_quota_status_caution
        HomeQuotaStatus.Warning -> HomeStatusTone.Danger to R.string.home_quota_status_warning
        HomeQuotaStatus.Exhausted -> HomeStatusTone.Danger to R.string.home_quota_status_exhausted
        HomeQuotaStatus.Unavailable -> HomeStatusTone.Neutral to R.string.home_quota_status_unavailable
    }

@StringRes
internal fun String.toHomeErrorMessageResId(): Int =
    when (this) {
        "error_auth_required" -> R.string.error_auth_required
        "error_network" -> R.string.error_network
        else -> R.string.error_unknown
    }
