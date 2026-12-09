package com.kmnexus.quotameter.refresh

import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.domain.refresh.RefreshAttempt
import com.kmnexus.quotameter.domain.refresh.RefreshAttemptStatus

private val RETRYABLE_AUTH_HTTP_STATUSES = setOf(401, 403)

internal fun needsReauthAfterAuthFailure(
    previousAttempt: RefreshAttempt?,
    error: QuotaError,
): Boolean {
    if (error.httpStatus !in RETRYABLE_AUTH_HTTP_STATUSES) return true
    val previous = previousAttempt ?: return false
    return previous.status == RefreshAttemptStatus.Failed && previous.userActionRequired == true
}
