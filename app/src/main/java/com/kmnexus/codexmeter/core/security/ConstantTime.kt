package com.kmnexus.codexmeter.core.security

import java.security.MessageDigest

fun constantTimeEquals(left: String, right: String): Boolean =
    MessageDigest.isEqual(
        left.toByteArray(Charsets.UTF_8),
        right.toByteArray(Charsets.UTF_8),
    )
