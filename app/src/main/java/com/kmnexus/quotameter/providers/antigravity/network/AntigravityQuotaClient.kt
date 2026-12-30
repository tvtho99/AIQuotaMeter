package com.kmnexus.quotameter.providers.antigravity.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.antigravity.dto.AntigravityCodeAssistDto
import com.kmnexus.quotameter.providers.antigravity.dto.AntigravityOnboardDto
import com.kmnexus.quotameter.providers.antigravity.dto.AntigravityQuotaResponseDto
import com.kmnexus.quotameter.providers.antigravity.dto.AntigravityQuotaSummaryDto
import com.kmnexus.quotameter.providers.antigravity.dto.extractAntigravityProjectId
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

data class AntigravityModelQuota(
    val modelId: String,
    val label: String,
    val remainingFraction: Double?,
    val resetTime: String?,
)

class AntigravityQuotaClient(
    private val httpClient: ProviderHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val summaryBaseUrl: String = DEFAULT_SUMMARY_BASE_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchQuota(
        accessToken: String,
        cachedProjectId: String? = null,
    ): Result {
        val sanitizedToken = sanitizeHeaderValue(accessToken)
        return if (sanitizedToken == null) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_invalid_request"))
        } else {
            val headers = mapOf(
                "Authorization" to "Bearer $sanitizedToken",
                "Content-Type" to "application/json",
                "User-Agent" to USER_AGENT,
            )
            fetchQuotaAuthorized(headers, cachedProjectId?.trim()?.takeIf { it.isNotEmpty() })
        }
    }

    private suspend fun fetchQuotaAuthorized(
        headers: Map<String, String>,
        storedProject: String?,
    ): Result =
        when (val context = bootstrapContext(headers, storedProject)) {
            is BootstrapOutcome.TerminalFailure -> Result.Failure(context.error)
            is BootstrapOutcome.Ready -> {
                when (val summaryOutcome = fetchSummaryQuota(context.project, headers)) {
                    is SummaryOutcome.TerminalFailure -> Result.Failure(summaryOutcome.error)
                    is SummaryOutcome.Found -> Result.Success(
                        tier = context.tier,
                        summary = summaryOutcome.summary,
                        models = emptyList(),
                        projectId = context.project,
                    )
                    SummaryOutcome.Unavailable -> fetchPerModelQuota(context.project, context.tier, headers)
                }
            }
        }

    private suspend fun bootstrapContext(
        headers: Map<String, String>,
        storedProject: String?,
    ): BootstrapOutcome {
        val outcome = loadCodeAssist(headers)
        return when (outcome) {
            is CodeAssistOutcome.TerminalFailure -> BootstrapOutcome.TerminalFailure(outcome.error)
            CodeAssistOutcome.Failed -> BootstrapOutcome.Ready(project = storedProject, tier = null)
            is CodeAssistOutcome.Loaded -> {
                val tier = outcome.response?.currentTier?.name?.takeIf { it.isNotBlank() }
                    ?: outcome.response?.currentTier?.id?.takeIf { it.isNotBlank() }
                val knownProject = outcome.response?.cloudaicompanionProject.extractAntigravityProjectId()
                    ?: storedProject
                if (knownProject != null) {
                    BootstrapOutcome.Ready(project = knownProject, tier = tier)
                } else {
                    when (val resolution = resolveProject(outcome.response, headers)) {
                        is ProjectResolution.TerminalFailure -> BootstrapOutcome.TerminalFailure(resolution.error)
                        is ProjectResolution.Found -> BootstrapOutcome.Ready(project = resolution.project, tier = tier)
                        ProjectResolution.Unavailable -> BootstrapOutcome.Ready(project = null, tier = tier)
                    }
                }
            }
        }
    }

    private suspend fun fetchSummaryQuota(
        project: String?,
        headers: Map<String, String>,
    ): SummaryOutcome {
        val body = antigravityProjectBody(project)
        var outcome: SummaryOutcome = SummaryOutcome.Unavailable
        for (candidateBase in listOf(summaryBaseUrl, baseUrl).distinct()) {
            val attempt = tryFetchSummaryAt(candidateBase, body, headers)
            if (attempt !is SummaryOutcome.Unavailable) {
                outcome = attempt
                break
            }
        }
        return outcome
    }

    private suspend fun tryFetchSummaryAt(
        candidateBase: String,
        body: String,
        headers: Map<String, String>,
    ): SummaryOutcome {
        val response = try {
            httpClient.postJson("$candidateBase/v1internal:retrieveUserQuotaSummary", body, headers)
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        val terminal = response?.let { terminalAuthErrorOrNull(it.statusCode, it.body) }
        val decoded = response?.takeIf { terminal == null && it.statusCode in HTTP_SUCCESS_RANGE }
            ?.let { decode<AntigravityQuotaSummaryDto>(it.body) }
            ?.takeIf { it.hasKnownQuotaSummary() }
        return when {
            terminal != null -> SummaryOutcome.TerminalFailure(terminal)
            decoded != null -> SummaryOutcome.Found(decoded)
            else -> SummaryOutcome.Unavailable
        }
    }

    private suspend fun loadCodeAssist(headers: Map<String, String>): CodeAssistOutcome =
        try {
            val response = httpClient.postJson("$baseUrl/v1internal:loadCodeAssist", LOAD_CODE_ASSIST_BODY, headers)
            val terminal = terminalAuthErrorOrNull(response.statusCode, response.body)
            when {
                terminal != null -> CodeAssistOutcome.TerminalFailure(terminal)
                response.statusCode in HTTP_SUCCESS_RANGE ->
                    CodeAssistOutcome.Loaded(decode<AntigravityCodeAssistDto>(response.body))
                else -> CodeAssistOutcome.Failed
            }
        } catch (_: IOException) {
            CodeAssistOutcome.Failed
        } catch (_: IllegalArgumentException) {
            CodeAssistOutcome.Failed
        }

    private suspend fun resolveProject(
        codeAssist: AntigravityCodeAssistDto?,
        headers: Map<String, String>,
    ): ProjectResolution {
        val onboardOutcome = requestOnboardProject(codeAssist, headers)
        return if (onboardOutcome !is ProjectResolution.Unavailable) {
            onboardOutcome
        } else {
            pollProjectFromCodeAssist(headers)
        }
    }

    private suspend fun requestOnboardProject(
        codeAssist: AntigravityCodeAssistDto?,
        headers: Map<String, String>,
    ): ProjectResolution =
        try {
            val body = antigravityOnboardBody(pickAntigravityOnboardTier(codeAssist))
            val response = httpClient.postJson("$baseUrl/v1internal:onboardUser", body, headers)
            val terminal = terminalAuthErrorOrNull(response.statusCode, response.body)
            val onboarded = if (terminal == null && response.statusCode in HTTP_SUCCESS_RANGE) {
                decode<AntigravityOnboardDto>(response.body)
                    ?.response?.cloudaicompanionProject.extractAntigravityProjectId()
            } else {
                null
            }
            when {
                terminal != null -> ProjectResolution.TerminalFailure(terminal)
                onboarded != null -> ProjectResolution.Found(onboarded)
                else -> ProjectResolution.Unavailable
            }
        } catch (_: IOException) {
            ProjectResolution.Unavailable
        } catch (_: IllegalArgumentException) {
            ProjectResolution.Unavailable
        }

    private suspend fun pollProjectFromCodeAssist(headers: Map<String, String>): ProjectResolution {
        var resolved: ProjectResolution = ProjectResolution.Unavailable
        for (attempt in 0 until PROJECT_POLL_ATTEMPTS) {
            delay(PROJECT_POLL_DELAY_MS)
            resolved = when (val polled = loadCodeAssist(headers)) {
                is CodeAssistOutcome.TerminalFailure -> ProjectResolution.TerminalFailure(polled.error)
                is CodeAssistOutcome.Loaded -> polled.response?.cloudaicompanionProject
                    .extractAntigravityProjectId()
                    ?.let(ProjectResolution::Found)
                    ?: ProjectResolution.Unavailable
                CodeAssistOutcome.Failed -> ProjectResolution.Unavailable
            }
            if (resolved !is ProjectResolution.Unavailable) break
        }
        return resolved
    }

    private suspend fun fetchPerModelQuota(
        project: String?,
        tier: String?,
        headers: Map<String, String>,
    ): Result =
        when (val available = fetchAvailableModels(project, headers)) {
            is AvailableModelsOutcome.TerminalFailure -> Result.Failure(available.error)
            is AvailableModelsOutcome.PermissionDenied -> fetchFallbackBucketsOnly(project, tier, headers)
            is AvailableModelsOutcome.Failed -> Result.Failure(available.error)
            is AvailableModelsOutcome.Loaded -> resolvePerModelResult(available.models, project, tier, headers)
        }

    private suspend fun resolvePerModelResult(
        models: List<AntigravityModelQuota>,
        project: String?,
        tier: String?,
        headers: Map<String, String>,
    ): Result {
        val needsVerification = models.isNotEmpty() &&
            models.all { (it.remainingFraction ?: 0.0) >= ALL_FULL_PLACEHOLDER_FRACTION }
        return if (!needsVerification) {
            Result.Success(tier = tier, summary = null, models = models, projectId = project)
        } else {
            when (val outcome = fetchQuotaBuckets(project, headers)) {
                is QuotaBucketsOutcome.Failure -> Result.Failure(outcome.error)
                is QuotaBucketsOutcome.Loaded -> Result.Success(
                    tier = tier,
                    summary = null,
                    models = if (outcome.buckets.none { it.remainingFraction != null }) {
                        emptyList()
                    } else {
                        mergeAntigravityModels(models, outcome.buckets)
                    },
                    projectId = project,
                )
            }
        }
    }

    private suspend fun fetchAvailableModels(
        project: String?,
        headers: Map<String, String>,
    ): AvailableModelsOutcome {
        val body = antigravityProjectBody(project)
        var resolved: AvailableModelsOutcome? = null
        var lastError: QuotaError? = null
        var sawPermissionDenied = false
        for (candidateBase in listOf(baseUrl, summaryBaseUrl).distinct()) {
            when (val attempt = tryFetchModelsAt(candidateBase, body, headers)) {
                is AvailableModelsOutcome.TerminalFailure,
                is AvailableModelsOutcome.Loaded,
                -> {
                    resolved = attempt
                    break
                }
                AvailableModelsOutcome.PermissionDenied -> sawPermissionDenied = true
                is AvailableModelsOutcome.Failed -> lastError = attempt.error
            }
        }
        return resolved ?: if (sawPermissionDenied) {
            AvailableModelsOutcome.PermissionDenied
        } else {
            AvailableModelsOutcome.Failed(
                lastError ?: QuotaError.Network(diagnosticsDigest = "antigravity_network_error"),
            )
        }
    }

    private suspend fun tryFetchModelsAt(
        candidateBase: String,
        body: String,
        headers: Map<String, String>,
    ): AvailableModelsOutcome =
        try {
            val response = httpClient.postJson("$candidateBase/v1internal:fetchAvailableModels", body, headers)
            val terminal = terminalAuthErrorOrNull(response.statusCode, response.body)
            when {
                terminal != null -> AvailableModelsOutcome.TerminalFailure(terminal)
                response.statusCode == HTTP_FORBIDDEN -> AvailableModelsOutcome.PermissionDenied
                response.statusCode in HTTP_SUCCESS_RANGE -> parseAntigravityAvailableModels(json, response.body)
                    ?.let(AvailableModelsOutcome::Loaded)
                    ?: AvailableModelsOutcome.Failed(decodeFailure().error)
                else -> AvailableModelsOutcome.Failed(
                    QuotaError.Network(diagnosticsDigest = "antigravity_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            AvailableModelsOutcome.Failed(QuotaError.Network(diagnosticsDigest = "antigravity_network_error"))
        } catch (_: IllegalArgumentException) {
            AvailableModelsOutcome.Failed(QuotaError.Network(diagnosticsDigest = "antigravity_invalid_request"))
        }

    private suspend fun fetchFallbackBucketsOnly(
        project: String?,
        tier: String?,
        headers: Map<String, String>,
    ): Result =
        when (val outcome = fetchQuotaBuckets(project, headers)) {
            is QuotaBucketsOutcome.Failure -> Result.Failure(outcome.error)
            is QuotaBucketsOutcome.Loaded -> Result.Success(
                tier = tier,
                summary = null,
                models = mergeAntigravityModels(emptyList(), outcome.buckets),
                projectId = project,
            )
        }

    private suspend fun fetchQuotaBuckets(
        project: String?,
        headers: Map<String, String>,
    ): QuotaBucketsOutcome =
        try {
            val response = httpClient.postJson(
                "$baseUrl/v1internal:retrieveUserQuota",
                antigravityProjectBody(project),
                headers,
            )
            when (response.statusCode) {
                HTTP_UNAUTHORIZED -> QuotaBucketsOutcome.Failure(authRequired(response.statusCode).error)
                HTTP_FORBIDDEN -> QuotaBucketsOutcome.Failure(
                    if (isGoogleAccountVerificationError(json, response.body)) {
                        verificationRequiredError()
                    } else {
                        QuotaError.Network(diagnosticsDigest = "antigravity_permission_denied_$HTTP_FORBIDDEN")
                    },
                )
                HTTP_RATE_LIMITED -> QuotaBucketsOutcome.Failure(
                    QuotaError.Network(diagnosticsDigest = "antigravity_rate_limited_$HTTP_RATE_LIMITED"),
                )
                in HTTP_SUCCESS_RANGE -> decode<AntigravityQuotaResponseDto>(response.body)?.buckets
                    ?.let(QuotaBucketsOutcome::Loaded)
                    ?: QuotaBucketsOutcome.Failure(decodeFailure().error)
                else -> QuotaBucketsOutcome.Failure(
                    QuotaError.Network(diagnosticsDigest = "antigravity_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            QuotaBucketsOutcome.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_network_error"))
        } catch (_: IllegalArgumentException) {
            QuotaBucketsOutcome.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_invalid_request"))
        }

    private fun terminalAuthErrorOrNull(statusCode: Int, body: String): QuotaError? =
        when (statusCode) {
            HTTP_UNAUTHORIZED -> authRequired(statusCode).error
            HTTP_FORBIDDEN -> if (isGoogleAccountVerificationError(json, body)) verificationRequiredError() else null
            HTTP_RATE_LIMITED -> QuotaError.Network(diagnosticsDigest = "antigravity_rate_limited_$HTTP_RATE_LIMITED")
            else -> null
        }

    private inline fun <reified T> decode(body: String): T? =
        try {
            json.decodeFromString<T>(body)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun authRequired(statusCode: Int): Result.Failure =
        Result.Failure(
            QuotaError.AuthRequired(
                httpStatus = statusCode,
                diagnosticsDigest = "antigravity_auth_required_$statusCode",
            ),
        )

    private fun verificationRequiredError(): QuotaError.AuthRequired =
        QuotaError.AuthRequired(
            httpStatus = HTTP_FORBIDDEN,
            diagnosticsDigest = VERIFICATION_REQUIRED_DIGEST,
        )

    private fun decodeFailure(): Result.Failure =
        Result.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_decode_error"))

    sealed interface Result {
        data class Success(
            val tier: String?,
            val summary: AntigravityQuotaSummaryDto?,
            val models: List<AntigravityModelQuota>,
            val projectId: String? = null,
        ) : Result

        data class Failure(val error: QuotaError) : Result
    }

    companion object {
        private const val DEFAULT_BASE_URL = "https://cloudcode-pa.googleapis.com"
        private const val DEFAULT_SUMMARY_BASE_URL = "https://daily-cloudcode-pa.googleapis.com"

        /**
         * The quota endpoints require the Hub client family (Cloud Code) user agent.
         * The server version-gates Gemini 4 quota data: hub versions up to 2.15 receive a
         * summary without the Gemini group at all, while 2.18 and newer receive both the
         * Gemini and the Claude/GPT groups (measured against production on 2026-12-12,
         * GitHub issue #16, ADR-0003).
         */
        const val USER_AGENT = "antigravity/hub/2.39.0 android/arm64"
        const val VERIFICATION_REQUIRED_DIGEST = "antigravity_verification_required_403"
        private const val LOAD_CODE_ASSIST_BODY =
            """{"metadata":{"ideType":"ANTIGRAVITY","platform":"PLATFORM_UNSPECIFIED","pluginType":"GEMINI"}}"""
        private const val ALL_FULL_PLACEHOLDER_FRACTION = 0.999
        private const val PROJECT_POLL_ATTEMPTS = 5
        private const val PROJECT_POLL_DELAY_MS = 2_000L
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_RATE_LIMITED = 429
        private val HTTP_SUCCESS_RANGE = 200..299
    }
}

private sealed interface BootstrapOutcome {
    data class Ready(val project: String?, val tier: String?) : BootstrapOutcome
    data class TerminalFailure(val error: QuotaError) : BootstrapOutcome
}

private sealed interface CodeAssistOutcome {
    data class Loaded(val response: AntigravityCodeAssistDto?) : CodeAssistOutcome
    data class TerminalFailure(val error: QuotaError) : CodeAssistOutcome
    data object Failed : CodeAssistOutcome
}

private sealed interface ProjectResolution {
    data class Found(val project: String) : ProjectResolution
    data object Unavailable : ProjectResolution
    data class TerminalFailure(val error: QuotaError) : ProjectResolution
}

private sealed interface SummaryOutcome {
    data class Found(val summary: AntigravityQuotaSummaryDto) : SummaryOutcome
    data class TerminalFailure(val error: QuotaError) : SummaryOutcome
    data object Unavailable : SummaryOutcome
}

private sealed interface AvailableModelsOutcome {
    data class Loaded(val models: List<AntigravityModelQuota>) : AvailableModelsOutcome
    data object PermissionDenied : AvailableModelsOutcome
    data class TerminalFailure(val error: QuotaError) : AvailableModelsOutcome
    data class Failed(val error: QuotaError) : AvailableModelsOutcome
}

private sealed interface QuotaBucketsOutcome {
    data class Loaded(val buckets: List<AntigravityQuotaResponseDto.QuotaBucket>) : QuotaBucketsOutcome
    data class Failure(val error: QuotaError) : QuotaBucketsOutcome
}
