package com.kmnexus.quotameter.refresh

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

fun interface ExchangeRateRefresher {
    suspend fun refreshExchangeRates()
}

class QuotaRefreshWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
) : CoroutineWorker(appContext, workerParameters) {
    override suspend fun doWork(): Result {
        return when (QuotaRefreshWorkerOutcome.fromDependencies(applicationContext as? QuotaRefreshDependenciesProvider)) {
            QuotaRefreshWorkerOutcome.Success -> Result.success()
            QuotaRefreshWorkerOutcome.Retry -> if (runAttemptCount >= MAX_RETRY_ATTEMPTS) {
                Result.success()
            } else {
                Result.retry()
            }
            QuotaRefreshWorkerOutcome.Failure -> Result.failure()
        }
    }

    companion object {
        const val MAX_RETRY_ATTEMPTS = 3
    }
}

interface QuotaRefreshDependenciesProvider {
    val refreshCoordinator: RefreshCoordinator

    val exchangeRateRefresher: ExchangeRateRefresher
        get() = ExchangeRateRefresher { }

    suspend fun activeQuotaRefreshAccounts(): List<ProviderAccount>
}

enum class QuotaRefreshWorkerOutcome {
    Success,
    Retry,
    Failure;

    companion object {
        suspend fun fromDependencies(provider: QuotaRefreshDependenciesProvider?): QuotaRefreshWorkerOutcome {
            val dependencies = provider ?: return Failure
            val results = MultiAccountRefreshRunner(
                refreshCoordinator = dependencies.refreshCoordinator,
                exchangeRateRefresher = dependencies.exchangeRateRefresher,
            ).refresh(
                accounts = dependencies.activeQuotaRefreshAccounts(),
                trigger = RefreshTrigger.Periodic,
            )
            return when {
                results.any { it.isRetryableFailure() } -> Retry
                results.any { it is RefreshResult.Failure } -> Failure
                else -> Success
            }
        }
    }
}

class MultiAccountRefreshRunner(
    private val refreshCoordinator: RefreshCoordinator,
    private val parallelism: Int = DEFAULT_PARALLELISM,
    private val exchangeRateRefresher: ExchangeRateRefresher = ExchangeRateRefresher { },
) {
    init {
        require(parallelism > 0) { "parallelism must be positive" }
    }

    suspend fun refresh(
        accounts: List<ProviderAccount>,
        trigger: RefreshTrigger,
    ): List<RefreshResult> = supervisorScope {
        suspendRunCatching { exchangeRateRefresher.refreshExchangeRates() }
        val semaphore = Semaphore(parallelism)
        accounts
            .map { account ->
                async {
                    semaphore.withPermit {
                        suspendRunCatching {
                            refreshCoordinator.refresh(account = account, trigger = trigger)
                        }.getOrElse {
                            RefreshResult.Failure(
                                error = QuotaError.Network(diagnosticsDigest = UNEXPECTED_REFRESH_FAILURE_DIGEST),
                                lastKnownGood = null,
                            )
                        }
                    }
                }
            }
            .awaitAll()
    }

    companion object {
        const val DEFAULT_PARALLELISM = 4
        private const val UNEXPECTED_REFRESH_FAILURE_DIGEST = "multi_account_refresh_unexpected_error"
    }
}

private fun RefreshResult.isRetryableFailure(): Boolean =
    this is RefreshResult.Failure && error.retryable
