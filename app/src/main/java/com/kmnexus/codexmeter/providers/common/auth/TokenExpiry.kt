package com.kmnexus.codexmeter.providers.common.auth

import com.kmnexus.codexmeter.domain.refresh.QuotaError
import java.time.DateTimeException
import java.time.Instant

private const val IMPORTER_AUTH_ERROR_KEY = "error_auth_required"
private const val IMPORTER_NETWORK_ERROR_KEY = "error_network"

internal fun safeTokenExpiresAtEpochSeconds(now: Instant, expiresInSeconds: Long?): Long? {
    val ttl = expiresInSeconds?.takeIf { it > 0L } ?: return null
    return try {
        now.plusSeconds(ttl).epochSecond
    } catch (_: ArithmeticException) {
        null
    } catch (_: DateTimeException) {
        null
    }
}

internal fun QuotaError.toSafeImporterMessageKey(): String =
    if (this is QuotaError.AuthRequired) IMPORTER_AUTH_ERROR_KEY else IMPORTER_NETWORK_ERROR_KEY
