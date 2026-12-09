package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceStore
import com.kmnexus.quotameter.domain.settings.NotificationPreferences
import com.kmnexus.quotameter.refresh.CurrentQuotaStatePublisher
import com.kmnexus.quotameter.refresh.PerAccountQuotaEffectPublisher
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import kotlinx.coroutines.CancellationException

internal class RepublishingNotificationPreferenceStore(
    private val delegate: NotificationPreferenceStore,
    private val currentQuotaStateLoader: HomeCurrentQuotaStateLoader,
    private val currentQuotaStatePublisher: CurrentQuotaStatePublisher,
    private val perAccountEffectsPublisher: PerAccountQuotaEffectPublisher =
        PerAccountQuotaEffectPublisher { },
    private val stateGuard: VersionedStateGuard,
    private val notificationTargetBoundary: com.kmnexus.quotameter.notification.NotificationTargetBoundary =
        com.kmnexus.quotameter.notification.NotificationTargetBoundary(),
) : NotificationPreferenceStore {
    override suspend fun notificationPreferences(): NotificationPreferences =
        delegate.notificationPreferences()

    override suspend fun updateNotificationPreferences(preferences: NotificationPreferences) {
        stateGuard.beginEdit()
        try {
            notificationTargetBoundary.serialize {
                delegate.updateNotificationPreferences(preferences)
            }
        } finally {
            stateGuard.endEdit()
        }
        try {
            stateGuard.commitSerialized {
                val state = currentQuotaStateLoader.loadCurrentState()
                currentQuotaStatePublisher.publish(state)
                perAccountEffectsPublisher.publishAccountEffects(state)
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
        }
    }
}
