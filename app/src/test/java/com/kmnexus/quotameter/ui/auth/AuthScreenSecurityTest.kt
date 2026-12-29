package com.kmnexus.quotameter.ui.auth

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AuthScreenSecurityTest {
    private val baseContext: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `mapSafeAuthErrorMessage formats error_auth_required with selected provider across locales`() {
        val enContext = localizedContext(Locale.US)
        val viContext = localizedContext(Locale.forLanguageTag("vi"))
        val zhContext = localizedContext(Locale.SIMPLIFIED_CHINESE)

        assertEquals(
            "Log in again to refresh Antigravity quota.",
            mapSafeAuthErrorMessage(enContext, "error_auth_required", R.string.auth_verification_failed, "Antigravity"),
        )
        assertEquals(
            "Đăng nhập lại để làm mới hạn mức Antigravity.",
            mapSafeAuthErrorMessage(viContext, "error_auth_required", R.string.auth_verification_failed, "Antigravity"),
        )
        assertEquals(
            "请重新登录后刷新 Antigravity 额度。",
            mapSafeAuthErrorMessage(zhContext, "error_auth_required", R.string.auth_verification_failed, "Antigravity"),
        )
        assertEquals(
            "Log in again to refresh Claude quota.",
            mapSafeAuthErrorMessage(enContext, "error_auth_required", R.string.auth_verification_failed, "Claude"),
        )
        assertEquals(
            "Log in again to refresh Codex quota.",
            mapSafeAuthErrorMessage(enContext, "error_auth_required", R.string.auth_verification_failed, "Codex"),
        )
    }

    @Test
    fun `mapSafeAuthErrorMessage preserves Antigravity specific and fallback messages`() {
        assertEquals(
            "Unable to complete Antigravity sign-in (antigravity_http_502). Check your network or proxy and try again.",
            mapSafeAuthErrorMessage(
                baseContext,
                "antigravity_sign_in_network:antigravity_http_502",
                R.string.auth_verification_failed,
                "Antigravity",
            ),
        )
        assertEquals(
            "Log in again to refresh Cursor quota.",
            mapSafeAuthErrorMessage(
                baseContext,
                safeKey = null,
                fallbackResId = R.string.error_auth_required,
                providerDisplayName = "Cursor",
            ),
        )
        assertEquals(
            "Verification failed. Please try again.",
            mapSafeAuthErrorMessage(
                baseContext,
                safeKey = "unmapped_key",
                fallbackResId = R.string.auth_verification_failed,
                providerDisplayName = "Antigravity",
            ),
        )
    }

    @Test
    fun `mapSafeAuthErrorMessage maps oauth_code_missing across locales`() {
        val enContext = localizedContext(Locale.US)
        val viContext = localizedContext(Locale.forLanguageTag("vi"))
        val zhContext = localizedContext(Locale.SIMPLIFIED_CHINESE)

        assertEquals(
            "Sign-in did not return an authorization code. Please try again.",
            mapSafeAuthErrorMessage(enContext, "oauth_code_missing", R.string.auth_verification_failed, "Antigravity"),
        )
        assertEquals(
            "Đăng nhập không trả về mã ủy quyền. Vui lòng thử lại.",
            mapSafeAuthErrorMessage(viContext, "oauth_code_missing", R.string.auth_verification_failed, "Antigravity"),
        )
        assertEquals(
            "登录未返回授权码，请重试。",
            mapSafeAuthErrorMessage(zhContext, "oauth_code_missing", R.string.auth_verification_failed, "Antigravity"),
        )
    }

    private fun localizedContext(locale: Locale): Context {
        val config = Configuration(baseContext.resources.configuration).apply {
            setLocale(locale)
        }
        return baseContext.createConfigurationContext(config)
    }
}
