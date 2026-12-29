package com.kmnexus.quotameter.providers.codex.auth

import com.kmnexus.quotameter.providers.common.auth.JwtPayloadDecoder
import kotlinx.serialization.json.JsonObject

internal object CodexJwtClaims {
    private const val OPENAI_AUTH_CLAIMS_KEY = "https://api.openai.com/auth"
    private const val OPENAI_PROFILE_CLAIMS_KEY = "https://api.openai.com/profile"
    private const val CHATGPT_ACCOUNT_ID_CLAIM = "chatgpt_account_id"
    private const val EMAIL_CLAIM = "email"

    fun chatGptAccountId(jwt: String?): String? = with(JwtPayloadDecoder) {
        authClaim(jwt, CHATGPT_ACCOUNT_ID_CLAIM)
            ?: decode(jwt)?.strictString(CHATGPT_ACCOUNT_ID_CLAIM)
    }

    fun email(jwt: String?): String? = with(JwtPayloadDecoder) {
        authClaim(jwt, EMAIL_CLAIM)
            ?: decode(jwt)?.strictString(EMAIL_CLAIM)
            ?: nestedClaim(jwt, OPENAI_PROFILE_CLAIMS_KEY, EMAIL_CLAIM)
    }

    private fun authClaim(jwt: String?, name: String): String? =
        nestedClaim(jwt, OPENAI_AUTH_CLAIMS_KEY, name)

    private fun nestedClaim(jwt: String?, container: String, name: String): String? =
        with(JwtPayloadDecoder) {
            (decode(jwt)?.get(container) as? JsonObject)
                ?.strictString(name)
        }
}
