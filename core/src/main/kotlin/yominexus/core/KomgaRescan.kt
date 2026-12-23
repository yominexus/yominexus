package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import java.time.Instant

private val logger = KotlinLogging.logger {}

/** The single coalesced rescan request, kept by whoever owns the database. */
interface KomgaScanStore {
    /** Records that the library changed; it may be scanned once [debounceSeconds] have passed. */
    fun requestScan(
        now: Long = Instant.now().epochSecond,
        debounceSeconds: Long,
    ): KomgaScanIntentDataClass

    fun requestImmediateScan(now: Long = Instant.now().epochSecond): KomgaScanIntentDataClass

    fun claimDueScan(now: Long = Instant.now().epochSecond): KomgaScanIntentDataClass?

    /** False when the library changed again during the scan, so another one is owed. */
    fun completeScan(
        runningGeneration: Long,
        now: Long = Instant.now().epochSecond,
        debounceSeconds: Long,
    ): Boolean

    fun failScan(
        runningGeneration: Long,
        error: String,
        retryable: Boolean,
        retryAt: Long,
        now: Long = Instant.now().epochSecond,
        debounceSeconds: Long,
    ): Boolean

    /** Returns a scan a shutdown interrupted to the queue. */
    fun recoverInterruptedScan(
        now: Long = Instant.now().epochSecond,
        debounceSeconds: Long,
    ): Int

    fun releaseClaim(
        runningGeneration: Long,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    /** Earliest instant a requested scan may run, or null without one. */
    fun nextDueAt(now: Long = Instant.now().epochSecond): Long?
}

/**
 * The built-in publication listener that makes the configured Komga library stale.
 *
 * It deliberately performs no HTTP: a publication only records a coalesced rescan intent and wakes
 * the Komga worker, so publication latency never depends on Komga being reachable. While Komga is not
 * usable there is nothing to record: configuring it requests a scan of the whole library anyway.
 */
class KomgaRescanPublicationListener(
    private val store: KomgaScanStore,
    private val configuration: () -> KomgaRescanConfiguration,
    private val debounceSeconds: () -> Long,
    private val now: () -> Long,
    private val onIntentRecorded: () -> Unit,
) : ChapterRevisionPublicationListener {
    override suspend fun onPublished(event: ChapterPublicationEvent) {
        requestScan("publishing chapter ${event.payload.chapterKey}")
    }

    fun requestScan(cause: String) {
        when (val target = configuration()) {
            is KomgaRescanConfiguration.Invalid -> {
                logger.debug { "No Komga rescan requested: ${target.reason}" }
            }

            is KomgaRescanConfiguration.Valid -> {
                store.requestScan(now = now(), debounceSeconds = debounceSeconds())
                logger.debug { "Komga rescan requested after $cause" }
                onIntentRecorded()
            }
        }
    }
}

/**
 * One Komga scan attempt.
 *
 * The processor never interprets HTTP itself: it asks the isolated client and maps the three possible
 * outcomes onto the durable intent. A scan is only attempted while Komga is usable, and the claim is
 * released on cancellation so a shutdown can never leave the intent claimed by nobody.
 */
class KomgaRescanProcessor(
    private val store: KomgaScanStore,
    private val configuration: () -> KomgaRescanConfiguration,
    private val client: () -> KomgaRescanClient,
    private val debounceSeconds: () -> Long,
    private val retryIntervalSeconds: () -> Long,
    private val now: () -> Long = { Instant.now().epochSecond },
) {
    /**
     * Scans once when an intent is due.
     *
     * Returns true only when a scan was actually attempted, which is what lets the worker sleep
     * instead of spinning while there is nothing to do.
     */
    suspend fun scanDue(): Boolean {
        val target = configuration()
        if (target !is KomgaRescanConfiguration.Valid) {
            // not configured: no connection may ever be opened, and the intent stays pending
            return false
        }

        val claimed = store.claimDueScan(now()) ?: return false
        val runningGeneration = claimed.runningGeneration ?: return false

        val outcome =
            try {
                client().rescan(target.request)
            } catch (e: CancellationException) {
                store.releaseClaim(runningGeneration, now())
                throw e
            } catch (e: Exception) {
                // A raw throwable must never be logged or persisted here: its message can carry the
                // request URL or the resolved target. Only a bounded, redacted, static diagnostic may
                // escape this boundary, so the exception type is all that is reported.
                val reason =
                    komgaReason(
                        "the Komga scan could not be performed (${e.javaClass.simpleName})",
                        target.request.redactions,
                    )
                logger.warn { "The Komga scan attempt could not be performed: $reason" }
                KomgaRescanOutcome.RetryableFailure(reason)
            }

        apply(outcome, runningGeneration)
        return true
    }

    private fun apply(
        outcome: KomgaRescanOutcome,
        runningGeneration: Long,
    ) {
        when (outcome) {
            is KomgaRescanOutcome.Success -> {
                val completed = store.completeScan(runningGeneration, now(), debounceSeconds())
                if (!completed) {
                    logger.info { "The Komga library changed again while it was being scanned; another scan is queued" }
                }
            }

            is KomgaRescanOutcome.RetryableFailure -> {
                logger.warn { "The Komga scan failed and will be retried: ${outcome.reason}" }
                store.failScan(
                    runningGeneration = runningGeneration,
                    error = outcome.reason,
                    retryable = true,
                    retryAt = saturatingEpochAdd(now(), retryIntervalSeconds().coerceAtLeast(1)),
                    now = now(),
                    debounceSeconds = debounceSeconds(),
                )
            }

            is KomgaRescanOutcome.HardFailure -> {
                logger.error { "The Komga scan failed until it is retried explicitly: ${outcome.reason}" }
                store.failScan(
                    runningGeneration = runningGeneration,
                    error = outcome.reason,
                    retryable = false,
                    retryAt = now(),
                    now = now(),
                    debounceSeconds = debounceSeconds(),
                )
            }
        }
    }
}

/**
 * Records an immediate scan intent when the configured target is usable.
 *
 * Every transition to a usable target has to scan the library that was already published, even when
 * no publication event is undelivered, so a usable target always records a fresh request. When a scan
 * of the previous target is still in flight the request keeps its claim and only bumps the generation,
 * which fences the old outcome and makes a second concurrent claim impossible. An unusable target
 * records nothing at all, so it can never open a connection.
 *
 * Returns true when a scan was requested.
 */
fun applyKomgaConfigurationChange(
    store: KomgaScanStore,
    configuration: () -> KomgaRescanConfiguration,
): Boolean {
    if (configuration() !is KomgaRescanConfiguration.Valid) {
        return false
    }

    // requestImmediateScan is not debounced and revives a FAILED intent, so a configuration change
    // both scans now and is the way out of a failure that no retry would otherwise clear.
    store.requestImmediateScan()
    return true
}

/**
 * The single-concurrency Komga rescan worker.
 *
 * It needs a timer because a debounced intent is only claimable after its quiet period, and it must
 * sleep instead of polling when nothing is pending: a pending intent is either already due or carries
 * the persisted instant it becomes due.
 */
class KomgaRescanLoop(
    private val store: KomgaScanStore,
    private val processor: KomgaRescanProcessor,
    private val configuration: () -> KomgaRescanConfiguration,
    private val debounceSeconds: () -> Long,
    private val now: () -> Long = { Instant.now().epochSecond },
) {
    private val worker =
        ChapterRevisionWorkerLoop(
            workerName = "Komga rescan",
            beforeFirstDrain = { store.recoverInterruptedScan(now(), debounceSeconds()) },
            idleTimeoutMillis = { idleTimeoutMillis() },
            drainOnce = { processor.scanDue() },
        )

    fun start() = worker.start()

    fun stop() = worker.stop()

    fun notifyWorkAvailable() = worker.notifyWorkAvailable()

    private fun idleTimeoutMillis(): Long? {
        if (configuration() !is KomgaRescanConfiguration.Valid) {
            // nothing can be scanned while Komga is not usable; a configuration change wakes the loop
            return null
        }

        val dueAt = store.nextDueAt(now()) ?: return null
        return waitMillisUntil(dueAt, now(), MIN_WAIT_MILLIS)
    }

    private companion object {
        /** Bounded below so a due-but-unclaimable intent can never spin the loop. */
        const val MIN_WAIT_MILLIS = 1_000L
    }
}
