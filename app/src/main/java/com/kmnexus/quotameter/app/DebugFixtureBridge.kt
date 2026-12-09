package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.data.local.db.QuotaMeterDatabase
import com.kmnexus.quotameter.data.preferences.CurrentAccountStore
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.account.DeletedAccountStateCleaner
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceStore
import java.time.Clock

class DebugFixtureBridge internal constructor(
    val database: QuotaMeterDatabase,
    val sessionStore: SecureSessionStore,
    val currentAccountStore: CurrentAccountStore,
    val clock: Clock,
    val stateGuard: VersionedStateGuard,
    val deletedAccountStateCleaner: DeletedAccountStateCleaner? = null,
    val notificationPreferenceStore: NotificationPreferenceStore? = null,
    val republishCurrentState: (suspend () -> Unit)? = null,
)
