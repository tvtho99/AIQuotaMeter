package com.kmnexus.quotameter.providers.grok.auth

import com.kmnexus.quotameter.providers.common.auth.JwtPayloadDecoder

internal object GrokJwtClaims {
    private const val EMAIL_CLAIM = "email"
    private const val NAME_CLAIM = "name"
    private const val SUB_CLAIM = "sub"
    private const val EXPIRATION_CLAIM = "exp"

    fun email(jwt: String?): String? = stringClaim(jwt, EMAIL_CLAIM)

    fun name(jwt: String?): String? = stringClaim(jwt, NAME_CLAIM)

    fun sub(jwt: String?): String? = stringClaim(jwt, SUB_CLAIM)

    fun expirationEpochSeconds(jwt: String?): Long? = with(JwtPayloadDecoder) {
        decode(jwt)?.finiteEpochSeconds(EXPIRATION_CLAIM)?.takeIf { it > 0L }
    }

    private fun stringClaim(jwt: String?, name: String): String? = with(JwtPayloadDecoder) {
        decode(jwt)?.strictString(name)
    }
}
