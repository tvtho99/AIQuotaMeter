package com.kmnexus.quotameter.core.concurrency

import kotlinx.coroutines.CancellationException

@Suppress("TooGenericExceptionCaught")
inline fun <R> suspendRunCatching(block: () -> R): Result<R> =
    try {
        Result.success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (exception: Exception) {
        Result.failure(exception)
    }
