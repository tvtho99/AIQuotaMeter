package com.kmnexus.quotameter.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.datastore.preferences.core.Preferences
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import com.kmnexus.quotameter.QuotaMeterApp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.core.i18n.AppLocaleController
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal suspend fun loadWidgetConfigurationResult(
    logWarning: (String) -> Unit = { Log.w(TAG, it) },
    loader: suspend () -> WidgetConfigurationScreenState,
): WidgetConfigurationLoadResult =
    suspendRunCatching {
        WidgetConfigurationLoadResult.Loaded(loader())
    }.getOrElse { error ->
        logWarning("widget_config_load_failed:${error.javaClass.simpleName}")
        WidgetConfigurationLoadResult.Error
    }

internal suspend fun saveWidgetConfigurationWithFallback(
    loadState: suspend () -> WidgetQuotaState,
    persistConfigAndOptionalState: suspend (WidgetQuotaState?) -> Unit,
    render: suspend () -> Unit,
    logWarning: (String) -> Unit = { Log.w(TAG, it) },
): WidgetSaveOutcome {
    val loadedState = suspendRunCatching { loadState() }
        .onFailure { error ->
            logWarning("widget_config_state_load_failed:${error.javaClass.simpleName}")
        }
        .getOrNull()
    return persistAndRenderWidgetConfiguration(
        persist = { persistConfigAndOptionalState(loadedState) },
        render = render,
        logWarning = logWarning,
    )
}

internal suspend fun persistAndRenderWidgetConfiguration(
    persist: suspend () -> Unit,
    render: suspend () -> Unit,
    logWarning: (String) -> Unit = { Log.w(TAG, it) },
): WidgetSaveOutcome {
    val persisted = suspendRunCatching { persist() }
        .onFailure { error ->
            logWarning("widget_config_persist_failed:${error.javaClass.simpleName}")
        }
        .isSuccess
    if (!persisted) return WidgetSaveOutcome.SaveFailed

    val rendered = suspendRunCatching { render() }
        .onFailure { error ->
            logWarning("widget_config_render_failed:${error.javaClass.simpleName}")
        }
        .isSuccess
    return if (rendered) {
        WidgetSaveOutcome.SavedAndRendered
    } else {
        WidgetSaveOutcome.SavedRenderFailed
    }
}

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
                    loadState = { loadConfigurationState(appWidgetId) },
                    onCancel = { finish() },
                    onSave = { selectedAccounts, windowIds, onFailure ->
                        saveConfiguration(appWidgetId, selectedAccounts, windowIds, onFailure)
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
        val info = if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)
        } else {
            null
        }
        val rejection = when {
            !validAction -> "action"
            appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID -> "id"
            info == null -> "info"
            info.provider != expectedProvider -> "provider"
            else -> null
        }
        if (rejection != null) {
            Log.w(TAG, "widget_config_rejected:$rejection")
            Toast.makeText(
                this,
                getString(R.string.widget_config_rejected_format, rejection),
                Toast.LENGTH_LONG,
            ).show()
        }
        return appWidgetId.takeIf { rejection == null }
    }

    private fun configureDialogWindow() {
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.setDimAmount(WIDGET_CONFIG_DIM_AMOUNT)
        window?.decorView?.filterTouchesWhenObscured = true
        runCatching {
            window?.setHideOverlayWindows(true)
        }.onFailure { error ->
            Log.w(TAG, "widget_config_hide_overlay_denied:${error.javaClass.simpleName}")
        }
    }

    private suspend fun loadConfigurationState(appWidgetId: Int): WidgetConfigurationLoadResult =
        loadWidgetConfigurationResult {
            withContext(Dispatchers.IO) {
                val app = application as QuotaMeterApp
                val glanceId = GlanceAppWidgetManager(this@QuotaMeterWidgetConfigurationActivity)
                    .getGlanceIdBy(appWidgetId)
                val preferences = getAppWidgetState<Preferences>(
                    context = this@QuotaMeterWidgetConfigurationActivity,
                    definition = PreferencesGlanceStateDefinition,
                    glanceId = glanceId,
                )
                buildConfigurationScreenState(
                    configuration = preferences.toWidgetQuotaConfiguration(),
                    accounts = app.accountListUseCase.loadAccounts(),
                    defaultWindowId = app.primaryQuotaWindowPreferenceStore.primaryQuotaWindowId().value,
                )
            }
        }

    private fun buildConfigurationScreenState(
        configuration: WidgetQuotaConfiguration,
        accounts: com.kmnexus.quotameter.domain.account.AccountListResult,
        defaultWindowId: String,
    ): WidgetConfigurationScreenState {
        val selectableAccounts = accounts.accounts.filterNot { it.status == AccountStatus.Deleted }
        val matchedAccounts = configuration.selectedAccounts.filter { sel ->
            selectableAccounts.any {
                it.providerId.value == sel.providerId && it.localAccountId.value == sel.localAccountId
            }
        }
        val initialAccounts = matchedAccounts.ifEmpty {
            val defaultAccount = selectableAccounts.firstOrNull {
                it.localAccountId == accounts.defaultAccountId
            } ?: selectableAccounts.firstOrNull()
            if (defaultAccount != null) {
                listOf(
                    WidgetAccountSelection(
                        providerId = defaultAccount.providerId.value,
                        localAccountId = defaultAccount.localAccountId.value,
                    ),
                )
            } else {
                emptyList()
            }
        }
        val windowOptionsByAccount = selectableAccounts.associate { account ->
            val options = accounts.latestQuotaSnapshots[account.localAccountId]?.windows
                ?.let(::buildWidgetWindowOptions)
                .orEmpty()
            account.localAccountId.value to options
        }
        val unionWindowIds = initialAccounts
            .flatMap { windowOptionsByAccount[it.localAccountId].orEmpty() }
            .distinctBy { it.windowId }
            .map { it.windowId }
        val initialSelection = if (initialAccounts.isEmpty()) {
            emptyList()
        } else {
            resolveInitialWindowSelection(
                storedWindowIds = configuration.selectedWindowIds,
                availableWindowIds = unionWindowIds,
                defaultWindowId = defaultWindowId,
            )
        }
        return WidgetConfigurationScreenState(
            accounts = selectableAccounts,
            selectedAccounts = initialAccounts,
            selectedWindowIds = initialSelection,
            defaultWindowId = defaultWindowId,
            currentAccountId = accounts.defaultAccountId?.value,
            windowOptionsByAccount = windowOptionsByAccount,
        )
    }

    private fun saveConfiguration(
        appWidgetId: Int,
        selectedAccounts: List<WidgetAccountSelection>,
        selectedWindowIds: List<String>,
        onFailure: () -> Unit,
    ) {
        lifecycleScope.launch {
            val app = application as QuotaMeterApp
            val configuration = WidgetQuotaConfiguration(
                selectedAccounts = selectedAccounts.take(WIDGET_MAX_ACCOUNTS),
                selectedWindowIds = selectedWindowIds,
            )
            val outcome = saveWidgetConfigurationWithFallback(
                loadState = {
                    withContext(Dispatchers.IO) {
                        app.widgetQuotaStateLoader.loadWidgetQuotaState(configuration)
                    }
                },
                persistConfigAndOptionalState = { widgetState ->
                    val glanceId = GlanceAppWidgetManager(this@QuotaMeterWidgetConfigurationActivity)
                        .getGlanceIdBy(appWidgetId)
                    updateAppWidgetState(this@QuotaMeterWidgetConfigurationActivity, glanceId) { preferences ->
                        preferences.writeWidgetQuotaConfiguration(configuration)
                        if (widgetState != null) {
                            preferences.writeWidgetQuotaState(widgetState)
                        }
                    }
                },
                render = {
                    val glanceId = GlanceAppWidgetManager(this@QuotaMeterWidgetConfigurationActivity)
                        .getGlanceIdBy(appWidgetId)
                    QuotaMeterWidget().update(this@QuotaMeterWidgetConfigurationActivity, glanceId)
                },
            )
            if (outcome.shouldFinishOk) {
                finishWithSavedResult(appWidgetId)
            } else {
                onFailure()
            }
        }
    }

    internal fun finishWithSavedResult(appWidgetId: Int) {
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private companion object {
        const val WIDGET_CONFIG_DIM_AMOUNT = 0.32f
    }
}

private const val TAG = "QuotaMeterWidgetConfig"
