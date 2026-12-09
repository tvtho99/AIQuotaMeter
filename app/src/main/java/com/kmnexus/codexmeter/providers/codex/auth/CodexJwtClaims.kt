package com.kmnexus.codexmeter.providers.codex.auth

import com.kmnexus.codexmeter.providers.common.auth.JwtPayloadDecoder
import kotlinx.serialization.json.JsonObject

internal object CodexJwtClaims {
    private const val OPENAI_AUTH_CLAIMS_KEY = "https://api.openai.com/auth"
    private const val CHATGPT_ACCOUNT_ID_CLAIM = "chatgpt_account_id"
    private const val EMAIL_CLAIM = "email"

    fun chatGptAccountId(jwt: String?): String? =
        authClaim(jwt, CHATGPT_ACCOUNT_ID_CLAIM)

    fun email(jwt: String?): String? = with(JwtPayloadDecoder) {
        authClaim(jwt, EMAIL_CLAIM)
            ?: decode(jwt)?.strictString(EMAIL_CLAIM)
    }

    private fun authClaim(jwt: String?, name: String): String? = with(JwtPayloadDecoder) {
        (decode(jwt)?.get(OPENAI_AUTH_CLAIMS_KEY) as? JsonObject)
            ?.strictString(name)
    }
}
