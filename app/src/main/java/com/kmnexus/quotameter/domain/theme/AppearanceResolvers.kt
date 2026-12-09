package com.kmnexus.quotameter.domain.theme

fun resolveDarkAppearance(mode: ThemeMode, systemDark: Boolean): Boolean =
    when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> systemDark
    }
