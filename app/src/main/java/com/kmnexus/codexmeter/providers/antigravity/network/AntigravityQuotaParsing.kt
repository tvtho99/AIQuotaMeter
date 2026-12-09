package com.kmnexus.codexmeter.providers.antigravity.network

import com.kmnexus.codexmeter.providers.antigravity.dto.AntigravityAvailableModelsDto
import com.kmnexus.codexmeter.providers.antigravity.dto.AntigravityCodeAssistDto
import com.kmnexus.codexmeter.providers.antigravity.dto.AntigravityQuotaResponseDto
import java.net.URI
import java.net.URISyntaxException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val GOOGLE_ACCOUNTS_HOST = "accounts.google.com"
private const val EMPTY_BODY = "{}"
private val VERIFY_ACCOUNT_PATTERN = Regex("\\bverify (?:your )?account\\b", RegexOption.IGNORE_CASE)
private val URL_PATTERN = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)

internal fun isGoogleAccountVerificationError(json: Json, body: String): Boolean {
    val detail = extractAntigravityErrorMessage(json, body)
    return detail != null &&
        VERIFY_ACCOUNT_PATTERN.containsMatchIn(detail) &&
        URL_PATTERN.findAll(detail).any { match ->
            try {
                URI(match.value).host.equals(GOOGLE_ACCOUNTS_HOST, ignoreCase = true)
            } catch (_: URISyntaxException) {
                false
            }
        }
}

private fun extractAntigravityErrorMessage(json: Json, body: String): String? {
    val root = try {
        json.parseToJsonElement(body) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: return null
    val nestedError = root["error"] as? JsonObject
    return listOf(
        nestedError?.get("message"),
        root["message"],
        root["error_description"],
        root["error"],
    ).firstNotNullOfOrNull { element ->
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
    }
}

internal fun mergeAntigravityModels(
    models: List<AntigravityModelQuota>,
    buckets: List<AntigravityQuotaResponseDto.QuotaBucket>,
): List<AntigravityModelQuota> {
    val bucketByModel = linkedMapOf<String, AntigravityQuotaResponseDto.QuotaBucket>()
    for (bucket in buckets) {
        val modelId = bucket.modelId ?: continue
        bucketByModel.putIfAbsent(modelId, bucket)
    }
    val merged = models.map { model ->
        val bucket = bucketByModel[model.modelId] ?: return@map model
        model.copy(
            remainingFraction = bucket.remainingFraction ?: 0.0,
            resetTime = bucket.resetTime ?: model.resetTime,
        )
    }.toMutableList()
    val modelIds = models.mapTo(HashSet()) { it.modelId }
    for ((modelId, bucket) in bucketByModel) {
        if (modelId in modelIds) continue
        merged += AntigravityModelQuota(
            modelId = modelId,
            label = modelId,
            remainingFraction = bucket.remainingFraction ?: 0.0,
            resetTime = bucket.resetTime,
        )
    }
    return merged
}

internal fun pickAntigravityOnboardTier(codeAssist: AntigravityCodeAssistDto?): String? {
    if (codeAssist == null) return null
    return codeAssist.allowedTiers.firstOrNull { it.isDefault == true && !it.id.isNullOrBlank() }?.id
        ?: codeAssist.allowedTiers.firstOrNull { !it.id.isNullOrBlank() }?.id
        ?: codeAssist.paidTier?.id?.takeIf { it.isNotBlank() }
        ?: codeAssist.currentTier?.id?.takeIf { it.isNotBlank() }
}

internal fun parseAntigravityAvailableModels(json: Json, body: String): List<AntigravityModelQuota>? {
    val parsed = try {
        json.decodeFromString<AntigravityAvailableModelsDto>(body)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: return null
    return parsed.models.mapNotNull { (modelId, entry) ->
        val quota = entry.quotaInfo ?: return@mapNotNull null
        AntigravityModelQuota(
            modelId = modelId,
            label = entry.displayName?.takeIf { it.isNotBlank() }
                ?: entry.label?.takeIf { it.isNotBlank() }
                ?: modelId,
            remainingFraction = quota.remainingFraction,
            resetTime = quota.resetTime,
        )
    }
}

internal fun antigravityProjectBody(project: String?): String {
    if (project == null) return EMPTY_BODY
    return buildJsonObject { put("project", project) }.toString()
}

internal fun antigravityOnboardBody(tierId: String?): String = buildJsonObject {
    tierId?.let { put("tierId", it) }
    put(
        "metadata",
        buildJsonObject {
            put("ideType", "ANTIGRAVITY")
            put("platform", "PLATFORM_UNSPECIFIED")
            put("pluginType", "GEMINI")
        },
    )
}.toString()
