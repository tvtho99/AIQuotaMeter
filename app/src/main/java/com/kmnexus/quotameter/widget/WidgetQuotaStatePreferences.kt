package com.kmnexus.quotameter.widget

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.ProviderRegistry
import java.time.Instant

internal fun Preferences.toWidgetQuotaState(): WidgetQuotaState {
    val providerId = this[WidgetQuotaPreferenceKeys.providerId]
    return WidgetQuotaState(
        status = enumValue(WidgetQuotaPreferenceKeys.status, WidgetQuotaStatus.NoAccount),
        providerName = this[WidgetQuotaPreferenceKeys.providerName] ?: DEFAULT_PROVIDER_NAME,
        providerId = providerId,
        localAccountId = this[WidgetQuotaPreferenceKeys.localAccountId],
        accountName = this[WidgetQuotaPreferenceKeys.accountName],
        tone = enumValue(WidgetQuotaPreferenceKeys.tone, WidgetQuotaTone.Neutral),
        clickTarget = enumValue(WidgetQuotaPreferenceKeys.clickTarget, WidgetClickTarget.Home),
        fields = readFields(),
        isUnconfigured = this[WidgetQuotaPreferenceKeys.isUnconfigured] ?: true,
        hasAccounts = this[WidgetQuotaPreferenceKeys.hasAccounts] ?: false,
        providerIconRes = providerId?.takeIf { it.isNotBlank() }?.let { ProviderRegistry.iconFor(ProviderId(it)) },
        accounts = readAccounts(),
    )
}

internal fun Preferences.needsInitialWidgetHydration(): Boolean {
    if (this[WidgetQuotaPreferenceKeys.status] == null) return true
    val isUnconfigured = this[WidgetQuotaPreferenceKeys.isUnconfigured] ?: true
    val hasAccounts = this[WidgetQuotaPreferenceKeys.hasAccounts] ?: false
    return isUnconfigured && !hasAccounts
}

internal fun Preferences.toWidgetQuotaConfiguration(): WidgetQuotaConfiguration {
    val multiAccounts = this[WidgetQuotaPreferenceKeys.configAccounts].decodeAccounts()
    val accounts = multiAccounts.ifEmpty {
        val providerId = this[WidgetQuotaPreferenceKeys.configProviderId]?.takeIf { it.isNotBlank() }
        val localAccountId = this[WidgetQuotaPreferenceKeys.configLocalAccountId]?.takeIf { it.isNotBlank() }
        if (providerId != null && localAccountId != null) {
            listOf(WidgetAccountSelection(providerId, localAccountId))
        } else {
            emptyList()
        }
    }
    return WidgetQuotaConfiguration(
        selectedAccounts = accounts.take(WIDGET_MAX_ACCOUNTS),
        selectedWindowIds = this[WidgetQuotaPreferenceKeys.configWindowIds].decodeWindowIds(),
    )
}

internal fun MutablePreferences.writeWidgetQuotaConfiguration(configuration: WidgetQuotaConfiguration) {
    val capped = configuration.selectedAccounts
        .filter { it.providerId.isNotBlank() && it.localAccountId.isNotBlank() }
        .distinct()
        .take(WIDGET_MAX_ACCOUNTS)
    putOrRemove(
        WidgetQuotaPreferenceKeys.configAccounts,
        capped.takeIf { it.isNotEmpty() }?.joinToString(ACCOUNT_SEPARATOR) {
            "${it.providerId}$ACCOUNT_FIELD_SEPARATOR${it.localAccountId}"
        },
    )
    val single = capped.singleOrNull()
    putOrRemove(WidgetQuotaPreferenceKeys.configProviderId, single?.providerId)
    putOrRemove(WidgetQuotaPreferenceKeys.configLocalAccountId, single?.localAccountId)
    putOrRemove(
        WidgetQuotaPreferenceKeys.configWindowIds,
        configuration.selectedWindowIds.takeIf { it.isNotEmpty() }?.joinToString(WINDOW_ID_SEPARATOR),
    )
}

internal fun MutablePreferences.writeWidgetQuotaState(state: WidgetQuotaState) {
    this[WidgetQuotaPreferenceKeys.status] = state.status.name
    this[WidgetQuotaPreferenceKeys.providerName] = state.providerName
    putOrRemove(WidgetQuotaPreferenceKeys.providerId, state.providerId)
    putOrRemove(WidgetQuotaPreferenceKeys.localAccountId, state.localAccountId)
    putOrRemove(WidgetQuotaPreferenceKeys.accountName, state.accountName)
    this[WidgetQuotaPreferenceKeys.tone] = state.tone.name
    this[WidgetQuotaPreferenceKeys.clickTarget] = state.clickTarget.name
    this[WidgetQuotaPreferenceKeys.isUnconfigured] = state.isUnconfigured
    this[WidgetQuotaPreferenceKeys.hasAccounts] = state.hasAccounts
    writeFields(state.fields)
    writeAccounts(state.accounts)
}

internal fun MutablePreferences.clearWidgetQuotaStateIfAccountMatches(
    providerId: String,
    localAccountId: String,
): Boolean {
    val currentState = toWidgetQuotaState()
    val currentConfiguration = toWidgetQuotaConfiguration()
    val configurationMatches = currentConfiguration.accountMatches(providerId, localAccountId)
    val rowMatches = currentState.accounts.any {
        it.providerId == providerId && it.localAccountId == localAccountId
    }
    val singleStateMatches = currentState.providerId == providerId &&
        currentState.localAccountId == localAccountId
    if (!configurationMatches && !rowMatches && !singleStateMatches) {
        return false
    }
    if (configurationMatches) {
        val nextConfig = currentConfiguration.withoutAccount(providerId, localAccountId)
        writeWidgetQuotaConfiguration(
            if (nextConfig.selectedAccounts.isEmpty()) WidgetQuotaConfiguration() else nextConfig,
        )
    }
    val remainingRows = currentState.accounts.filterNot {
        it.providerId == providerId && it.localAccountId == localAccountId
    }
    if (currentState.accounts.isNotEmpty()) {
        writeWidgetQuotaState(stateAfterRowRemoval(currentState, remainingRows))
    } else if (singleStateMatches) {
        writeWidgetQuotaState(unconfiguredCopy(currentState))
    }
    return true
}

private fun stateAfterRowRemoval(
    currentState: WidgetQuotaState,
    remainingRows: List<WidgetAccountRow>,
): WidgetQuotaState =
    when {
        remainingRows.isEmpty() -> unconfiguredCopy(currentState)
        remainingRows.size == 1 -> {
            val sole = remainingRows.single()
            currentState.copy(
                status = sole.status,
                providerName = sole.providerName,
                providerId = sole.providerId,
                localAccountId = sole.localAccountId,
                accountName = sole.accountName,
                tone = sole.tone,
                clickTarget = WidgetClickTarget.Home,
                fields = listOfNotNull(sole.field),
                isUnconfigured = false,
                providerIconRes = sole.providerIconRes,
                accounts = emptyList(),
            )
        }
        else -> {
            val first = remainingRows.first()
            currentState.copy(
                status = first.status,
                providerName = first.providerName,
                providerId = first.providerId,
                localAccountId = first.localAccountId,
                accountName = first.accountName,
                tone = first.tone,
                fields = listOfNotNull(first.field),
                providerIconRes = first.providerIconRes,
                accounts = remainingRows,
            )
        }
    }

private fun unconfiguredCopy(currentState: WidgetQuotaState): WidgetQuotaState =
    currentState.copy(
        status = WidgetQuotaStatus.NoAccount,
        providerId = null,
        localAccountId = null,
        accountName = null,
        tone = WidgetQuotaTone.Neutral,
        clickTarget = WidgetClickTarget.Home,
        fields = emptyList(),
        isUnconfigured = true,
        providerIconRes = null,
        accounts = emptyList(),
    )

private const val WINDOW_ID_SEPARATOR = "\n"
private const val ACCOUNT_SEPARATOR = "\n"
private const val ACCOUNT_FIELD_SEPARATOR = "\t"

private fun String?.decodeWindowIds(): List<String> =
    this?.split(WINDOW_ID_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()

private fun String?.decodeAccounts(): List<WidgetAccountSelection> =
    this?.split(ACCOUNT_SEPARATOR)
        ?.mapNotNull { entry ->
            val parts = entry.split(ACCOUNT_FIELD_SEPARATOR, limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                WidgetAccountSelection(parts[0], parts[1])
            } else {
                null
            }
        }
        .orEmpty()

private fun Preferences.readFields(): List<WidgetField> {
    val count = (this[WidgetQuotaPreferenceKeys.fieldCount] ?: 0).coerceIn(0, WIDGET_MAX_FIELDS)
    return (0 until count).mapNotNull { i ->
        val windowId = this[WidgetQuotaPreferenceKeys.fieldWindowId(i)] ?: return@mapNotNull null
        WidgetField(
            windowId = windowId,
            isBalance = this[WidgetQuotaPreferenceKeys.fieldIsBalance(i)] ?: false,
            percent = this[WidgetQuotaPreferenceKeys.fieldPercent(i)],
            balanceAmount = this[WidgetQuotaPreferenceKeys.fieldBalanceAmount(i)],
            balanceCurrency = this[WidgetQuotaPreferenceKeys.fieldBalanceCurrency(i)],
            resetAt = this[WidgetQuotaPreferenceKeys.fieldResetAt(i)]?.toInstantOrNull(),
            tone = enumValue(WidgetQuotaPreferenceKeys.fieldTone(i), WidgetQuotaTone.Neutral),
            limitWindowSeconds = this[WidgetQuotaPreferenceKeys.fieldLimitWindowSeconds(i)],
        )
    }
}

private fun MutablePreferences.writeFields(fields: List<WidgetField>) {
    val capped = fields.take(WIDGET_MAX_FIELDS)
    this[WidgetQuotaPreferenceKeys.fieldCount] = capped.size
    for (i in 0 until WIDGET_MAX_FIELDS) {
        val field = capped.getOrNull(i)
        if (field == null) {
            remove(WidgetQuotaPreferenceKeys.fieldWindowId(i))
            remove(WidgetQuotaPreferenceKeys.fieldIsBalance(i))
            remove(WidgetQuotaPreferenceKeys.fieldPercent(i))
            remove(WidgetQuotaPreferenceKeys.fieldBalanceAmount(i))
            remove(WidgetQuotaPreferenceKeys.fieldBalanceCurrency(i))
            remove(WidgetQuotaPreferenceKeys.fieldResetAt(i))
            remove(WidgetQuotaPreferenceKeys.fieldTone(i))
            remove(WidgetQuotaPreferenceKeys.fieldLimitWindowSeconds(i))
        } else {
            this[WidgetQuotaPreferenceKeys.fieldWindowId(i)] = field.windowId
            this[WidgetQuotaPreferenceKeys.fieldIsBalance(i)] = field.isBalance
            putOrRemove(WidgetQuotaPreferenceKeys.fieldPercent(i), field.percent)
            putOrRemove(WidgetQuotaPreferenceKeys.fieldBalanceAmount(i), field.balanceAmount)
            putOrRemove(WidgetQuotaPreferenceKeys.fieldBalanceCurrency(i), field.balanceCurrency)
            putOrRemove(WidgetQuotaPreferenceKeys.fieldResetAt(i), field.resetAt?.toString())
            this[WidgetQuotaPreferenceKeys.fieldTone(i)] = field.tone.name
            putOrRemove(WidgetQuotaPreferenceKeys.fieldLimitWindowSeconds(i), field.limitWindowSeconds)
        }
    }
}

private fun Preferences.readAccounts(): List<WidgetAccountRow> {
    val count = (this[WidgetQuotaPreferenceKeys.accountCount] ?: 0).coerceIn(0, WIDGET_MAX_ACCOUNTS)
    return (0 until count).mapNotNull { i ->
        val providerId = this[WidgetAccountPreferenceKeys.acctProviderId(i)] ?: return@mapNotNull null
        val localAccountId = this[WidgetAccountPreferenceKeys.acctLocalAccountId(i)] ?: return@mapNotNull null
        val hasField = this[WidgetAccountPreferenceKeys.acctHasField(i)] ?: false
        val field = if (hasField) {
            this[WidgetAccountFieldPreferenceKeys.acctFieldWindowId(i)]?.let { windowId ->
                WidgetField(
                    windowId = windowId,
                    isBalance = this[WidgetAccountFieldPreferenceKeys.acctFieldIsBalance(i)] ?: false,
                    percent = this[WidgetAccountFieldPreferenceKeys.acctFieldPercent(i)],
                    balanceAmount = this[WidgetAccountFieldPreferenceKeys.acctFieldBalanceAmount(i)],
                    balanceCurrency = this[WidgetAccountFieldPreferenceKeys.acctFieldBalanceCurrency(i)],
                    resetAt = this[WidgetAccountFieldPreferenceKeys.acctFieldResetAt(i)]?.toInstantOrNull(),
                    tone = enumValue(
                        WidgetAccountFieldPreferenceKeys.acctFieldTone(i),
                        WidgetQuotaTone.Neutral,
                    ),
                    limitWindowSeconds = this[WidgetAccountFieldPreferenceKeys.acctFieldLimitWindowSeconds(i)],
                )
            }
        } else {
            null
        }
        WidgetAccountRow(
            status = enumValue(WidgetAccountPreferenceKeys.acctStatus(i), WidgetQuotaStatus.NoData),
            providerName = this[WidgetAccountPreferenceKeys.acctProviderName(i)] ?: providerId,
            providerId = providerId,
            localAccountId = localAccountId,
            accountName = this[WidgetAccountPreferenceKeys.acctAccountName(i)],
            tone = enumValue(WidgetAccountPreferenceKeys.acctTone(i), WidgetQuotaTone.Neutral),
            field = field,
            providerIconRes = providerId.takeIf { it.isNotBlank() }?.let { ProviderRegistry.iconFor(ProviderId(it)) },
        )
    }
}

private fun MutablePreferences.writeAccounts(accounts: List<WidgetAccountRow>) {
    val capped = accounts.take(WIDGET_MAX_ACCOUNTS)
    this[WidgetQuotaPreferenceKeys.accountCount] = capped.size
    for (i in 0 until WIDGET_MAX_ACCOUNTS) {
        val row = capped.getOrNull(i)
        if (row == null) {
            removeAccountKeys(i)
        } else {
            this[WidgetAccountPreferenceKeys.acctStatus(i)] = row.status.name
            this[WidgetAccountPreferenceKeys.acctProviderName(i)] = row.providerName
            this[WidgetAccountPreferenceKeys.acctProviderId(i)] = row.providerId
            this[WidgetAccountPreferenceKeys.acctLocalAccountId(i)] = row.localAccountId
            putOrRemove(WidgetAccountPreferenceKeys.acctAccountName(i), row.accountName)
            this[WidgetAccountPreferenceKeys.acctTone(i)] = row.tone.name
            writeAccountField(i, row.field)
        }
    }
}

private fun MutablePreferences.writeAccountField(i: Int, field: WidgetField?) {
    this[WidgetAccountPreferenceKeys.acctHasField(i)] = field != null
    if (field == null) {
        remove(WidgetAccountFieldPreferenceKeys.acctFieldWindowId(i))
        remove(WidgetAccountFieldPreferenceKeys.acctFieldIsBalance(i))
        remove(WidgetAccountFieldPreferenceKeys.acctFieldPercent(i))
        remove(WidgetAccountFieldPreferenceKeys.acctFieldBalanceAmount(i))
        remove(WidgetAccountFieldPreferenceKeys.acctFieldBalanceCurrency(i))
        remove(WidgetAccountFieldPreferenceKeys.acctFieldResetAt(i))
        remove(WidgetAccountFieldPreferenceKeys.acctFieldTone(i))
        remove(WidgetAccountFieldPreferenceKeys.acctFieldLimitWindowSeconds(i))
    } else {
        this[WidgetAccountFieldPreferenceKeys.acctFieldWindowId(i)] = field.windowId
        this[WidgetAccountFieldPreferenceKeys.acctFieldIsBalance(i)] = field.isBalance
        putOrRemove(WidgetAccountFieldPreferenceKeys.acctFieldPercent(i), field.percent)
        putOrRemove(WidgetAccountFieldPreferenceKeys.acctFieldBalanceAmount(i), field.balanceAmount)
        putOrRemove(WidgetAccountFieldPreferenceKeys.acctFieldBalanceCurrency(i), field.balanceCurrency)
        putOrRemove(WidgetAccountFieldPreferenceKeys.acctFieldResetAt(i), field.resetAt?.toString())
        this[WidgetAccountFieldPreferenceKeys.acctFieldTone(i)] = field.tone.name
        putOrRemove(WidgetAccountFieldPreferenceKeys.acctFieldLimitWindowSeconds(i), field.limitWindowSeconds)
    }
}

private fun MutablePreferences.removeAccountKeys(i: Int) {
    remove(WidgetAccountPreferenceKeys.acctStatus(i))
    remove(WidgetAccountPreferenceKeys.acctProviderName(i))
    remove(WidgetAccountPreferenceKeys.acctProviderId(i))
    remove(WidgetAccountPreferenceKeys.acctLocalAccountId(i))
    remove(WidgetAccountPreferenceKeys.acctAccountName(i))
    remove(WidgetAccountPreferenceKeys.acctTone(i))
    remove(WidgetAccountPreferenceKeys.acctHasField(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldWindowId(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldIsBalance(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldPercent(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldBalanceAmount(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldBalanceCurrency(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldResetAt(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldTone(i))
    remove(WidgetAccountFieldPreferenceKeys.acctFieldLimitWindowSeconds(i))
}

private inline fun <reified T : Enum<T>> Preferences.enumValue(
    key: Preferences.Key<String>,
    defaultValue: T,
): T =
    this[key]?.let { rawValue -> runCatching { enumValueOf<T>(rawValue) }.getOrNull() } ?: defaultValue

private fun MutablePreferences.putOrRemove(key: Preferences.Key<String>, value: String?) {
    if (value == null) remove(key) else this[key] = value
}

private fun MutablePreferences.putOrRemove(key: Preferences.Key<Int>, value: Int?) {
    if (value == null) remove(key) else this[key] = value
}

private fun String.toInstantOrNull(): Instant? = runCatching { Instant.parse(this) }.getOrNull()

internal object WidgetQuotaPreferenceKeys {
    val status = stringPreferencesKey("widget_quota_status")
    val providerName = stringPreferencesKey("widget_provider_name")
    val providerId = stringPreferencesKey("widget_provider_id")
    val localAccountId = stringPreferencesKey("widget_local_account_id")
    val accountName = stringPreferencesKey("widget_account_name")
    val tone = stringPreferencesKey("widget_tone")
    val clickTarget = stringPreferencesKey("widget_click_target")
    val isUnconfigured = booleanPreferencesKey("widget_is_unconfigured")
    val hasAccounts = booleanPreferencesKey("widget_has_accounts")
    val fieldCount = intPreferencesKey("widget_field_count")
    val accountCount = intPreferencesKey("widget_account_count")
    val configProviderId = stringPreferencesKey("widget_config_provider_id")
    val configLocalAccountId = stringPreferencesKey("widget_config_local_account_id")
    val configAccounts = stringPreferencesKey("widget_config_accounts")
    val configWindowIds = stringPreferencesKey("widget_config_window_ids")

    fun fieldWindowId(i: Int) = stringPreferencesKey("widget_field_${i}_window_id")
    fun fieldIsBalance(i: Int) = booleanPreferencesKey("widget_field_${i}_is_balance")
    fun fieldPercent(i: Int) = intPreferencesKey("widget_field_${i}_percent")
    fun fieldBalanceAmount(i: Int) = stringPreferencesKey("widget_field_${i}_balance_amount")
    fun fieldBalanceCurrency(i: Int) = stringPreferencesKey("widget_field_${i}_balance_currency")
    fun fieldResetAt(i: Int) = stringPreferencesKey("widget_field_${i}_reset_at")
    fun fieldTone(i: Int) = stringPreferencesKey("widget_field_${i}_tone")
    fun fieldLimitWindowSeconds(i: Int) = intPreferencesKey("widget_field_${i}_limit_window_seconds")
}

private object WidgetAccountPreferenceKeys {
    fun acctStatus(i: Int) = stringPreferencesKey("widget_acct_${i}_status")
    fun acctProviderName(i: Int) = stringPreferencesKey("widget_acct_${i}_provider_name")
    fun acctProviderId(i: Int) = stringPreferencesKey("widget_acct_${i}_provider_id")
    fun acctLocalAccountId(i: Int) = stringPreferencesKey("widget_acct_${i}_local_account_id")
    fun acctAccountName(i: Int) = stringPreferencesKey("widget_acct_${i}_account_name")
    fun acctTone(i: Int) = stringPreferencesKey("widget_acct_${i}_tone")
    fun acctHasField(i: Int) = booleanPreferencesKey("widget_acct_${i}_has_field")
}

private object WidgetAccountFieldPreferenceKeys {
    fun acctFieldWindowId(i: Int) = stringPreferencesKey("widget_acct_${i}_field_window_id")
    fun acctFieldIsBalance(i: Int) = booleanPreferencesKey("widget_acct_${i}_field_is_balance")
    fun acctFieldPercent(i: Int) = intPreferencesKey("widget_acct_${i}_field_percent")
    fun acctFieldBalanceAmount(i: Int) = stringPreferencesKey("widget_acct_${i}_field_balance_amount")
    fun acctFieldBalanceCurrency(i: Int) = stringPreferencesKey("widget_acct_${i}_field_balance_currency")
    fun acctFieldResetAt(i: Int) = stringPreferencesKey("widget_acct_${i}_field_reset_at")
    fun acctFieldTone(i: Int) = stringPreferencesKey("widget_acct_${i}_field_tone")
    fun acctFieldLimitWindowSeconds(i: Int) = intPreferencesKey("widget_acct_${i}_field_limit_window_seconds")
}

private const val DEFAULT_PROVIDER_NAME = "QuotaMeter"
