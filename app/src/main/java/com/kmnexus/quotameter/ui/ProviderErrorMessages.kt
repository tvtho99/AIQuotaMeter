package com.kmnexus.quotameter.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kmnexus.quotameter.R

internal fun Context.resolveProviderErrorMessage(
    @StringRes resId: Int,
    providerDisplayName: String,
): String =
    if (resId == R.string.error_auth_required) {
        getString(resId, providerDisplayName)
    } else {
        getString(resId)
    }

@Composable
internal fun providerErrorMessage(
    @StringRes resId: Int,
    providerDisplayName: String,
): String =
    if (resId == R.string.error_auth_required) {
        stringResource(resId, providerDisplayName)
    } else {
        stringResource(resId)
    }
