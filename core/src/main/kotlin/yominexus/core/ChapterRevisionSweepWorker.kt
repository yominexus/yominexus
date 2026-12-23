package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import java.io.File
import java.time.Instant

private val logger = KotlinLogging.logger {}

/** One claimed chapter together with the run settings it has to be processed under. */
data class ChapterRevisionSweepClaim(
    val item: ChapterRevisionSweepItemDataClass,
    val session: ChapterRevisionSweepSessionDataClass,
)

/** What one automatic tick decided to do. */
sealed interface ChapterRevisionSweepTick {
    data class Started(
        val session: ChapterRevisionSweepSessionDataClass,
        val itemCount: Int,
    ) : ChapterRevisionSweepTick

    /** the persisted due time has not been reached yet */
    data object NotDue : ChapterRevisionSweepTick

    /** another sweep owns the library; the due time is deferred rather than retried in a loop */
    data object Deferred : ChapterRevisionSweepTick

    data object NothingToSweep : ChapterRevisionSweepTick
}

/** Why a sweep records a candidate or skips a chapter; the skip reasons are persisted. */
object ChapterRevisionSweepReasons {
    /** The discovery reason a sweep of this kind records. */
    fun reasonFor(kind: ChapterRevisionSweepKind): ChapterRevisionDiscoveryReason =
        if (kind == ChapterRevisionSweepKind.SCHEDULED) {
            ChapterRevisionDiscoveryReason.PERIODIC_SWEEP
        } else {
            ChapterRevisionDiscoveryReason.MANUAL_SWEEP
        }

    /** The persisted reason a paused series records. */
    fun pausedSeriesReason(mangaId: Int?): String = "series $mangaId is paused, so nothing is fetched for it"

    /** The persisted reason a sweep found no archived baseline to compare. */
    fun noArchivedBaselineReason(): String = "the chapter has no archived revision to compare against"

    /** The persisted reason a sweep cannot acquire from the chapter's source. */
    fun sourceUnavailableReason(): String = "the chapter source is not installed"

    /** The persisted reason a sweep found an existing candidate still awaiting a decision. */
    fun openSweepCandidateReason(): String = "another candidate for this chapter is still open"

    /** The persisted reason a chapter that vanished from the library records. */
    fun chapterGoneReason(mangaId: Int?): String = "series $mangaId no longer has this chapter in the library"
}

/** The sessions, chapters and schedule of the sweeps, kept by whoever owns the database. */
interface ChapterSweepStore {
    fun claimNextDueItem(now: Long = Instant.now().epochSecond): ChapterRevisionSweepClaim?

    /** False once a claimed chapter was cancelled. */
    fun isProcessing(itemId: Int): Boolean

    /**
     * Records one revision candidate from the chapter the library already holds.
     *
     * Records nothing once the claim was cancelled, and returns null when the library no longer has
     * the chapter.
     */
    fun recordCandidate(
        claim: ChapterRevisionSweepClaim,
        now: Long = Instant.now().epochSecond,
    ): Int?

    fun completeItem(
        claim: ChapterRevisionSweepClaim,
        candidateCount: Int,
        now: Long = Instant.now().epochSecond,
    )

    fun failItem(
        claim: ChapterRevisionSweepClaim,
        error: Throwable?,
        now: Long = Instant.now().epochSecond,
    )

    fun markItemSkipped(
        claim: ChapterRevisionSweepClaim,
        reason: String,
        now: Long = Instant.now().epochSecond,
    )

    /** Returns chapters a shutdown left claimed to the queue. */
    fun recoverInterruptedItems(now: Long = Instant.now().epochSecond)

    /** Earliest instant a chapter of a running session is due, or null without one. */
    fun nextDueAt(now: Long = Instant.now().epochSecond): Long?

    /** Earliest instant the schedule wants to run, or null while it is disabled. */
    fun sweepDueAt(
        enabled: Boolean,
        now: Long = Instant.now().epochSecond,
    ): Long?

    /** Creates the schedule if it does not exist yet. */
    fun ensureSchedule(
        intervalSeconds: Long,
        now: Long = Instant.now().epochSecond,
    ): ChapterRevisionSweepScheduleDataClass

    fun recordScheduleStartFailure(
        deferSeconds: Long,
        now: Long = Instant.now().epochSecond,
    ): Boolean

    /** Starts the scheduled sweep if it is due. */
    fun runDueOccurrence(
        intervalSeconds: Long,
        deferSeconds: Long,
        newestPerSeries: Int,
        now: Long = Instant.now().epochSecond,
    ): ChapterRevisionSweepTick
}

/** What processing one chapter of a sweep produced. */
sealed interface ChapterRevisionSweepOutcome {
    /** the chapter was recorded as a revision candidate, which may be an already recorded one */
    data class Completed(
        val candidateCount: Int,
    ) : ChapterRevisionSweepOutcome

    /** the chapter does not qualify for a sweep, for a durable reason */
    data class Skipped(
        val reason: String,
    ) : ChapterRevisionSweepOutcome
}

/**
 * Processes one chapter of a sweep session.
 *
 * It never contacts a source and never refreshes a chapter list: it records exactly one revision
 * candidate from what the library already holds. That is what makes a sweep independent of the
 * extension being reachable, and what keeps a 34,350 item run from doing 34,350 source refreshes.
 */
class ChapterRevisionSweepProcessor(
    private val store: ChapterSweepStore,
) {
    fun process(
        claim: ChapterRevisionSweepClaim,
        now: Long = Instant.now().epochSecond,
    ): ChapterRevisionSweepOutcome {
        val item = claim.item

        // A cancel can land between the claim and this point. Every write below is fenced on
        // PROCESSING, so a cancelled chapter can neither record a candidate nor resurrect its run.
        if (!store.isProcessing(item.id)) {
            return ChapterRevisionSweepOutcome.Skipped(ChapterRevisionSweepReasons.chapterGoneReason(item.mangaId))
        }

        // A paused series is inert by definition: it records no revision and therefore fetches
        // nothing. The decision is taken from the policy the session snapshotted, so editing the
        // series mid-run cannot change what a running sweep does.
        if (item.policy == MangaAcquisitionPolicy.PAUSED) {
            return ChapterRevisionSweepOutcome.Skipped(ChapterRevisionSweepReasons.pausedSeriesReason(item.mangaId))
        }

        return store.recordCandidate(claim, now)?.let { ChapterRevisionSweepOutcome.Completed(it) }
            ?: ChapterRevisionSweepOutcome.Skipped(ChapterRevisionSweepReasons.chapterGoneReason(item.mangaId))
    }
}

/**
 * Single, global revision sweep worker.
 *
 * Concurrency is one on purpose: the sweep re-downloads content, so it is the heaviest thing this
 * server does and the persisted item delay - not this process - is what paces it. The same loop also
 * advances the persisted schedule, so there is exactly one place that decides what a sweep does next
 * and one wake signal that can never be lost.
 */
class ChapterRevisionSweepLoop(
    private val store: ChapterSweepStore,
    private val processor: ChapterRevisionSweepProcessor = ChapterRevisionSweepProcessor(store),
    private val enabled: () -> Boolean,
    private val intervalSeconds: () -> Long,
    private val newestPerSeries: () -> Int,
    private val deferSeconds: () -> Long,
    private val cleanupUnchanged: () -> Unit,
    private val cleanupDueAt: (Long) -> Long?,
    private val now: () -> Long = { Instant.now().epochSecond },
) {
    private val loop =
        ChapterRevisionWorkerLoop(
            workerName = "ChapterRevisionSweepWorker",
            beforeFirstDrain = {
                // A shutdown can leave a chapter claimed but unprocessed, and can leave an unchanged
                // revision whose staged pages were never removed.
                store.recoverInterruptedItems(now())
                cleanupUnchanged()
                // The schedule is created here rather than by the migration: its first due time is one
                // full interval in the future, which only the running server can express.
                store.ensureSchedule(intervalSeconds())
            },
            // A running session that is only waiting out its own delay still has a due time, a pending
            // schedule has one too, and a staged payload whose removal failed has a retry due time of
            // its own; taking the earliest of the three keeps the wait bounded without polling. With
            // none of them the worker sleeps until an explicit wake, because that is the only thing
            // that could produce new work.
            idleTimeoutMillis = {
                val current = now()
                val dueAt = listOfNotNull(store.nextDueAt(current), store.sweepDueAt(enabled()), cleanupDueAt(current)).minOrNull()
                dueAt?.let { waitMillisUntil(it, current, MINIMUM_IDLE_MILLIS) }
            },
            drainOnce = { drainOnce() },
        )

    fun start() = loop.start()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    fun stop() = loop.stop()

    private fun drainOnce(): Boolean {
        val current = now()
        val started = drainScheduledTick()
        val claimed = store.claimNextDueItem(current)
        if (claimed == null) {
            if (!started) {
                // nothing else to do: this is the natural place to remove the staged pages of
                // revisions that turned out to be unchanged
                cleanupUnchanged()
            }
            return started
        }

        processClaimed(claimed)
        return true
    }

    private fun processClaimed(claimed: ChapterRevisionSweepClaim) {
        try {
            when (val outcome = processor.process(claimed, now())) {
                is ChapterRevisionSweepOutcome.Completed -> store.completeItem(claimed, outcome.candidateCount, now())
                is ChapterRevisionSweepOutcome.Skipped -> store.markItemSkipped(claimed, outcome.reason, now())
            }
        } catch (e: CancellationException) {
            // the claimed chapter stays PROCESSING and is returned to the queue on the next start,
            // which keeps its attempts intact instead of recording a shutdown as a failure
            throw e
        } catch (e: Throwable) {
            // one broken chapter must never stop the run
            store.failItem(claimed, e, now())
        }
    }

    /**
     * Runs one automatic tick, persisting a backoff when the occurrence could not even be started.
     *
     * A failure leaves the occurrence's own due instant untouched, so the sweep it owes is retried
     * instead of being skipped; the persisted backoff only decides *when*. That is what keeps a
     * persistent start failure from turning the worker's idle floor into a one-second retry loop.
     *
     * @return true when a scheduled run was really started
     */
    fun drainScheduledTick(): Boolean {
        if (!enabled()) {
            return false
        }

        val current = now()
        store.ensureSchedule(intervalSeconds(), current)

        return try {
            store.runDueOccurrence(intervalSeconds(), deferSeconds(), newestPerSeries(), current) is ChapterRevisionSweepTick.Started
        } catch (e: CancellationException) {
            // a shutdown is not a failure of the occurrence: nothing is deferred and nothing is lost,
            // because an interrupted attempt never advanced the due instant
            throw e
        } catch (e: Throwable) {
            // The exception *type* is logged, never its message, which can carry database or filesystem
            // details. A crash before this commits costs one immediate retry, never the occurrence.
            store.recordScheduleStartFailure(deferSeconds(), current)
            logger.warn {
                "The scheduled chapter revision sweep could not be started and is retried after its backoff: " +
                    e.javaClass.simpleName
            }
            false
        }
    }
}

/**
 * Floor for the idle wait.
 *
 * A persisted due time in the past must not turn an idle wait into a busy loop.
 */
private const val MINIMUM_IDLE_MILLIS = 1_000L

/** How many unchanged revisions one cleanup pass removed or deferred. */
data class CleanupOutcome(
    val removed: Int,
    val deferred: Int,
)

/** how many unchanged revisions one cleanup pass removes at most */
const val UNCHANGED_CLEANUP_BATCH_SIZE = 25

/**
 * Removes the staged pages of unchanged revisions, earliest due time first.
 *
 * Only rows whose persisted due time has passed are attempted, so one directory that cannot be removed
 * right now cannot spin: its failure pushes the due time forward and lets the rows behind it be cleaned.
 * A cancellation is rethrown instead of being recorded, because a shutdown is not a failed removal.
 */
fun cleanupUnchangedStaging(
    store: ChapterRevisionStore,
    stagingRoot: File,
    retrySeconds: Long,
    limit: Int = UNCHANGED_CLEANUP_BATCH_SIZE,
    now: Long = Instant.now().epochSecond,
): CleanupOutcome {
    var removed = 0
    var deferred = 0

    store.unchangedRevisionsAwaitingCleanup(limit, now).forEach { revision ->
        val cleaned =
            try {
                ChapterRevisionStaging.deleteCandidate(stagingRoot, revision.candidateKey)
                store.markUnchangedStagingCleaned(revision.id, now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The staging path and the filesystem message are deliberately dropped: this root is
                // where the operator's own archive lives, so neither belongs in a shared log line.
                logger.debug { "staged pages of unchanged revision ${revision.id} could not be removed" }
                false
            }

        if (cleaned) {
            removed++
        } else {
            store.deferUnchangedStagingCleanup(revision.id, retrySeconds, now)
            deferred++
        }
    }

    return CleanupOutcome(removed, deferred)
}
