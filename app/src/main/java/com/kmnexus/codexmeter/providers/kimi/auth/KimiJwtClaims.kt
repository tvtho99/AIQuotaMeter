package com.kmnexus.codexmeter.providers.kimi.auth

import com.kmnexus.codexmeter.providers.common.auth.JwtPayloadDecoder

internal object KimiJwtClaims {
    private const val DEVICE_ID_CLAIM = "device_id"
    private const val SESSION_ID_CLAIM = "ssid"
    private const val TRAFFIC_ID_CLAIM = "sub"
    private const val EXPIRATION_CLAIM = "exp"

    data class Session(
        val deviceId: String?,
        val sessionId: String?,
        val trafficId: String?,
    )

    fun session(jwt: String?): Session = with(JwtPayloadDecoder) {
        val root = decode(jwt)
        Session(
            deviceId = root?.strictString(DEVICE_ID_CLAIM),
            sessionId = root?.strictString(SESSION_ID_CLAIM),
            trafficId = root?.strictString(TRAFFIC_ID_CLAIM),
        )
    }

    fun expirationEpochSeconds(jwt: String?): Long? = with(JwtPayloadDecoder) {
        decode(jwt)?.finiteEpochSeconds(EXPIRATION_CLAIM)?.takeIf { it > 0L }
    }
}
