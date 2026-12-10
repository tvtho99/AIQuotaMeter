package com.kmnexus.quotameter.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferences
import com.kmnexus.quotameter.domain.model.ProviderId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeDisplayPreferencesDataStoreTest {
    @Test
    fun `defaults to single account mode and null selected provider when unset`() = runTest {
        val store = store("home-display-default.preferences_pb")

        val preferences = store.homeDisplayPreferences()

        assertEquals(HomeDisplayMode.SingleAccount, preferences.displayMode)
        assertNull(preferences.selectedProviderId)
    }

    @Test
    fun `persists display mode and selected provider id`() = runTest {
        val store = store("home-display-persisted.preferences_pb")

        store.updateHomeDisplayPreferences(
            HomeDisplayPreferences(
                displayMode = HomeDisplayMode.ProviderAccounts,
                selectedProviderId = ProviderId("antigravity"),
            ),
        )

        val loaded = store.homeDisplayPreferences()
        assertEquals(HomeDisplayMode.ProviderAccounts, loaded.displayMode)
        assertEquals(ProviderId("antigravity"), loaded.selectedProviderId)
    }

    @Test
    fun `clearing selected provider removes stored key`() = runTest {
        val store = store("home-display-clear.preferences_pb")

        store.updateHomeDisplayPreferences(
            HomeDisplayPreferences(
                displayMode = HomeDisplayMode.ProviderAccounts,
                selectedProviderId = ProviderId("codex"),
            ),
        )
        store.updateHomeDisplayPreferences(
            HomeDisplayPreferences(
                displayMode = HomeDisplayMode.SingleAccount,
                selectedProviderId = null,
            ),
        )

        val loaded = store.homeDisplayPreferences()
        assertEquals(HomeDisplayMode.SingleAccount, loaded.displayMode)
        assertNull(loaded.selectedProviderId)
    }

    @Test
    fun `unknown stored display mode falls back to single account`() = runTest {
        val file = RuntimeEnvironment.getApplication()
            .preferencesDataStoreFile("home-display-unknown.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(produceFile = { file })
        dataStore.edit { prefs ->
            prefs[HomeDisplayPreferencesDataStore.Keys.HOME_DISPLAY_MODE] = "legacy_unknown_mode"
            prefs[HomeDisplayPreferencesDataStore.Keys.HOME_SELECTED_PROVIDER_ID] = "   "
        }
        val store = HomeDisplayPreferencesDataStore(dataStore)

        val loaded = store.homeDisplayPreferences()

        assertEquals(HomeDisplayMode.SingleAccount, loaded.displayMode)
        assertNull(loaded.selectedProviderId)
    }

    @Test
    fun `trims whitespace around stored provider id`() = runTest {
        val store = store("home-display-trim.preferences_pb")

        store.updateHomeDisplayPreferences(
            HomeDisplayPreferences(
                displayMode = HomeDisplayMode.ProviderAccounts,
                selectedProviderId = ProviderId("  antigravity  "),
            ),
        )

        val loaded = store.homeDisplayPreferences()
        assertEquals(ProviderId("antigravity"), loaded.selectedProviderId)
    }

    private fun store(fileName: String): HomeDisplayPreferencesDataStore =
        HomeDisplayPreferencesDataStore.create(
            file = RuntimeEnvironment.getApplication().preferencesDataStoreFile(fileName),
        )
}
