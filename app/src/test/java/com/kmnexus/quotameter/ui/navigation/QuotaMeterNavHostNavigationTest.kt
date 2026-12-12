package com.kmnexus.quotameter.ui.navigation

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.update.ApkStatus
import com.kmnexus.quotameter.domain.update.AppUpdateCheckResult
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import com.kmnexus.quotameter.domain.account.NoopAccountDeleteUseCase
import com.kmnexus.quotameter.domain.account.NoopAccountListUseCase
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStateFactory
import com.kmnexus.quotameter.ui.auth.AddAccountEntryMode
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import com.kmnexus.quotameter.ui.home.HomeRefreshUseCase
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class QuotaMeterNavHostNavigationTest {

    @get:Rule(order = 0)
    val registerComponentActivityRule = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val activityInfo = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            shadowOf(app.packageManager).addOrUpdateActivity(activityInfo)
            val componentName = ComponentName(app.packageName, ComponentActivity::class.java.name)
            check(app.packageManager.getActivityInfo(componentName, 0).name == ComponentActivity::class.java.name)
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    @Config(sdk = [35], qualifiers = "vi-rVN-w360dp-h800dp")
    fun `startup shows install for a saved release and respects later`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val release = AppUpdateInfo("99.0.0", "page", "url", "release.apk")
        val downloader = object : AppUpdateDownloadUseCase {
            override suspend fun status(update: AppUpdateInfo) = ApkStatus.Ready("content://downloads/42")
            override suspend fun download(update: AppUpdateInfo) = error("Already downloaded")
        }
        composeRule.setContent {
            QuotaMeterTheme {
                QuotaMeterNavHost(
                    accountListUseCase = NoopAccountListUseCase,
                    accountDeleteUseCase = NoopAccountDeleteUseCase,
                    homeCurrentQuotaStateLoader = HomeCurrentQuotaStateLoader { emptyQuotaState },
                    homeRefreshUseCase = HomeRefreshUseCase { emptyQuotaState },
                    appUpdateChecker = { AppUpdateCheckResult.UpdateAvailable(release) },
                    appUpdateDownloader = downloader,
                )
            }
        }
        val install = context.getString(R.string.settings_update_install)
        composeRule.onNode(hasText(install) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.settings_update_dialog_cancel)).performClick()
        composeRule.onNode(hasText(install) and hasAnyAncestor(isDialog())).assertDoesNotExist()
    }

    private val emptyQuotaState = CurrentQuotaStateFactory().create(
        account = null,
        latestSnapshot = null,
        latestAttempt = null,
        now = Instant.parse("2026-05-23T12:00:00Z"),
    )

    @Test
    fun `can switch back to Home tab after saving account from Account tab via ProviderSelectionSheet`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val homeLabel = context.getString(R.string.tab_home)
        val accountLabel = context.getString(R.string.tab_account)
        val settingsLabel = context.getString(R.string.tab_settings)
        val addAccountDesc = context.getString(R.string.account_add_account)
        lateinit var controller: NavHostController

        composeRule.setContent {
            controller = rememberNavController()
            QuotaMeterTheme {
                QuotaMeterNavHost(
                    navController = controller,
                    accountListUseCase = NoopAccountListUseCase,
                    accountDeleteUseCase = NoopAccountDeleteUseCase,
                    homeCurrentQuotaStateLoader = HomeCurrentQuotaStateLoader { emptyQuotaState },
                    homeRefreshUseCase = HomeRefreshUseCase { emptyQuotaState },
                )
            }
        }
        composeRule.waitForIdle()

        // Home -> Account -> Home -> Account (populate saved state)
        composeRule.onNodeWithText(accountLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(homeLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(accountLabel).performClick()
        composeRule.waitForIdle()

        // Open ProviderSelectionSheet and select Antigravity
        composeRule.onNodeWithContentDescription(addAccountDesc).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Antigravity").performClick()
        composeRule.waitForIdle()

        // Simulate navigateToAccountAfterSave()
        composeRule.runOnUiThread {
            controller.navigate(QuotaMeterRoute.Account.route) {
                popUpTo(controller.graph.findStartDestination().id) {
                    inclusive = false
                    saveState = false
                }
                launchSingleTop = true
                restoreState = false
            }
        }
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Account.route, controller.currentBackStackEntry?.destination?.route)

        // Tap Home tab
        composeRule.onNodeWithText(homeLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Home.route, controller.currentBackStackEntry?.destination?.route)

        // Tap Settings then Home again
        composeRule.onNodeWithText(settingsLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Settings.route, controller.currentBackStackEntry?.destination?.route)

        composeRule.onNodeWithText(homeLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Home.route, controller.currentBackStackEntry?.destination?.route)
    }

    @Test
    fun `can switch to Home tab after saving account when launched with AddAccount startDestination`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val homeLabel = context.getString(R.string.tab_home)
        val accountLabel = context.getString(R.string.tab_account)
        lateinit var controller: NavHostController

        composeRule.setContent {
            controller = rememberNavController()
            QuotaMeterTheme {
                QuotaMeterNavHost(
                    navController = controller,
                    startDestination = QuotaMeterRoute.AddAccount.route,
                    accountListUseCase = NoopAccountListUseCase,
                    accountDeleteUseCase = NoopAccountDeleteUseCase,
                    homeCurrentQuotaStateLoader = HomeCurrentQuotaStateLoader { emptyQuotaState },
                    homeRefreshUseCase = HomeRefreshUseCase { emptyQuotaState },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            controller.navigate(
                QuotaMeterRoute.AddAccount.routeFor(
                    AddAccountEntryMode.WebViewOAuthPkce(ProviderId("antigravity")),
                ),
            )
        }
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            controller.navigate(QuotaMeterRoute.Account.route) {
                popUpTo(controller.graph.findStartDestination().id) {
                    inclusive = false
                    saveState = false
                }
                launchSingleTop = true
                restoreState = false
            }
        }
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Account.route, controller.currentBackStackEntry?.destination?.route)

        // Tap Home tab even though Home was never on the back stack
        composeRule.onNodeWithText(homeLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Home.route, controller.currentBackStackEntry?.destination?.route)

        // Tap Account tab and back to Home again
        composeRule.onNodeWithText(accountLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Account.route, controller.currentBackStackEntry?.destination?.route)

        composeRule.onNodeWithText(homeLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(QuotaMeterRoute.Home.route, controller.currentBackStackEntry?.destination?.route)
    }
}
