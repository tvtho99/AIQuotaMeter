package com.kmnexus.quotameter.ui.auth

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.kmnexus.quotameter.BuildConfig
import com.kmnexus.quotameter.MainActivity

internal const val OAUTH_RETURN_HOST = "oauth"
internal const val OAUTH_RETURN_PATH = "/return"

internal fun oauthCallbackReturnUri(applicationId: String = BuildConfig.APPLICATION_ID): String =
    "$applicationId://$OAUTH_RETURN_HOST$OAUTH_RETURN_PATH"

class OAuthCallbackReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val returnIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }
        startActivity(returnIntent)
        finish()
    }
}
