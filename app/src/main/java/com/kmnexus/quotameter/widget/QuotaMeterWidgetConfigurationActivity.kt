package com.kmnexus.quotameter.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.datastore.preferences.core.Preferences
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import com.kmnexus.quotameter.QuotaMeterApp
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.core.i18n.AppLocaleController
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QuotaMeterWidgetConfigurationActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleController.wrapContextForLegacyApi(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        configureDialogWindow()

        val appWidgetId = resolveAuthorizedAppWidgetId()
        if (appWidgetId == null) {
            finish()
            return
        }

        setContent {
            QuotaMeterTheme {
                WidgetConfigurationRoute(
                    appWidgetId = appWidgetId,
                    loadState = {
                        loadConfigurationState(appWidgetId).also { loaded ->
                            if (loaded == null) finish()
                        }
                    },
                    onCancel = { finish() },
                    onSave = { account, windowIds, onFailure ->
                        saveConfiguration(appWidgetId, account, windowIds, onFailure)
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun resolveAuthorizedAppWidgetId(): Int? {
        val action = intent?.action
        val validAction = action == null || action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
        val appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val expectedProvider = ComponentName(this, QuotaMeterWidgetReceiver::class.java)
        val matchesProvider = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID &&
            AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider == expectedProvider
        return appWidgetId.takeIf { validAction && matchesProvider }
    }

    private fun configureDialogWindow() {
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.setDimAmount(WIDGET_CONFIG_DIM_AMOUNT)
        window?.decorView?.filterTouchesWhenObscured = true
        window?.setHideOverlayWindows(true)
    }

    private suspend fun loadConfigurationState(appWidgetId: Int): WidgetConfigurationScreenState? =
        suspendRunCatching {
            withContext(Dispatchers.IO) {
                val app = application as QuotaMeterApp
                val glanceId = GlanceAppWidgetManager(this@QuotaMeterWidgetConfigurationActivity)
                    .getGlanceIdBy(appWidgetId)
                val preferences = getAppWidgetState<Preferences>(
                    context = this@QuotaMeterWidgetConfigurationActivity,
                    definition = PreferencesGlanceStateDefinition,
                    glanceId = glanceId,
                )
                val configuration = preferences.toWidgetQuotaConfiguration()
                val accounts = app.accountListUseCase.loadAccounts()
                val selectableAccounts = accounts.accounts.filterNot { it.status == AccountStatus.Deleted }
                val selectedAccount = selectableAccounts.firstOrNull {
                    configuration.providerId == it.providerId.value &&
                        configuration.localAccountId == it.localAccountId.value
                } ?: selectableAccounts.firstOrNull { it.localAccountId == accounts.defaultAccountId }
                    ?: selectableAccounts.firstOrNull()

                val windowOptionsByAccount = selectableAccounts.associate { account ->
                    val options = accounts.latestQuotaSnapshots[account.localAccountId]?.windows
                        ?.let(::buildWidgetWindowOptions)
                        .orEmpty()
                    account.localAccountId.value to options
                }

                val defaultWindowId = app.primaryQuotaWindowPreferenceStore.primaryQuotaWindowId().value
                val available = windowOptionsByAccount[selectedAccount?.localAccountId?.value].orEmpty()
                    .map { it.windowId }
                val initialSelection = retainAvailableWindowIds(configuration.selectedWindowIds, available)
                    .ifEmpty {
                        listOfNotNull(available.firstOrNull { it == defaultWindowId } ?: available.firstOrNull())
                    }

                WidgetConfigurationScreenState(
                    accounts = selectableAccounts,
                    selectedProviderId = selectedAccount?.providerId?.value,
                    selectedLocalAccountId = selectedAccount?.localAccountId?.value,
                    selectedWindowIds = initialSelection,
                    defaultWindowId = defaultWindowId,
                    currentAccountId = accounts.defaultAccountId?.value,
                    windowOptionsByAccount = windowOptionsByAccount,
                )
            }
        }.getOrNull()

    private fun saveConfiguration(
        appWidgetId: Int,
        selectedAccount: WidgetConfigurationAccountSelection?,
        selectedWindowIds: List<String>,
        onFailure: () -> Unit,
    ) {
        lifecycleScope.launch {
            val saved = suspendRunCatching {
                val app = application as QuotaMeterApp
                val glanceId = GlanceAppWidgetManager(this@QuotaMeterWidgetConfigurationActivity)
                    .getGlanceIdBy(appWidgetId)
                val configuration = WidgetQuotaConfiguration(
                    providerId = selectedAccount?.providerId,
                    localAccountId = selectedAccount?.localAccountId,
                    selectedWindowIds = selectedWindowIds,
                )
                val widgetState = withContext(Dispatchers.IO) {
                    app.widgetQuotaStateLoader.loadWidgetQuotaState(configuration)
                }
                updateAppWidgetState(this@QuotaMeterWidgetConfigurationActivity, glanceId) { preferences ->
                    preferences.writeWidgetQuotaConfiguration(configuration)
                    preferences.writeWidgetQuotaState(widgetState)
                }
                QuotaMeterWidget().update(this@QuotaMeterWidgetConfigurationActivity, glanceId)
            }.isSuccess
            if (saved) {
                val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                setResult(Activity.RESULT_OK, result)
                finish()
            } else {
                onFailure()
            }
        }
    }

    private companion object {
        const val WIDGET_CONFIG_DIM_AMOUNT = 0.32f
    }
}
