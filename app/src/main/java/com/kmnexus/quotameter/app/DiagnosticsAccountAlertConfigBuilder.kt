package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.domain.settings.AccountQuotaAlertKey
import com.kmnexus.quotameter.ui.settings.DiagnosticsAccountAlertConfig
import java.security.MessageDigest

internal fun String.diagnosticsSafeHash(): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(toByteArray())
    return bytes.joinToString(separator = "") { byte -> "%02x".format(byte) }.take(12)
}

internal fun buildDiagnosticsAccountAlertConfigs(
    settings: Map<AccountQuotaAlertKey, Boolean>,
): List<DiagnosticsAccountAlertConfig> =
    settings.filterValues { it }
        .keys
        .groupBy { it.providerId.value to it.localAccountId.value }
        .map { (account, keys) ->
            DiagnosticsAccountAlertConfig(
                providerId = account.first,
                accountIdHash = "sha256:${account.second.diagnosticsSafeHash()}",
                enabledWindowIds = keys.map { it.windowId.value }.sorted(),
            )
        }
        .sortedWith(compareBy({ it.providerId }, { it.accountIdHash }))
