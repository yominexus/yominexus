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

/**
 * Acquires one candidate revision at a time: download to local staging, then validate.
 *
 * Acquisition never marks a chapter as downloaded and never writes into the archive; it only
 * produces a validated local copy that a later archival phase can commit.
 */
class ChapterRevisionAcquisitionProcessor(
    private val store: ChapterRevisionStore,
    private val source: ChapterSource,
    private val stagingRoot: () -> File,
    private val onAcquired: (ChapterRevisionDataClass) -> Unit = {},
    /**
     * Records that the completed candidate owes a page comparison.
     *
     * The archive is deliberately not woken in that case: the new revision's whole-chapter digest
     * proved it differs from what is archived, and the archive gate keeps it out of the commit queue
     * until the page comparison that explains the difference has run.
     */
    private val onVisualAnalysisDue: () -> Unit = {},
    private val cleanupRetrySeconds: () -> Long,
    /** Called after a removal was deferred, because the worker that retries it may be asleep. */
    private val onCleanupDeferred: () -> Unit = {},
) {
    private val logger = KotlinLogging.logger {}

    suspend fun process(claimed: ChapterRevisionDataClass) {
        val root = stagingRoot()
        val directory = ChapterRevisionStaging.directory(root, claimed.candidateKey)
        val relativeDirectory = ChapterRevisionStaging.relativeDirectory(claimed.candidateKey)

        try {
            // a finalized directory survived a crash, so it is re-validated without contacting the
            // source again instead of downloading the pages a second time
            val expectedPageCount =
                if (directory.isDirectory) {
                    null
                } else {
                    source.download(claimed.toSourceChapter(), root, claimed.candidateKey)
                }

            store.markDownloadedLocal(claimed.id, relativeDirectory)
            store.markValidating(claimed.id)

            when (val validation = ChapterRevisionStaging.validate(directory, expectedPageCount)) {
                is ChapterRevisionValidation.Invalid -> {
                    store.markValidationFailed(claimed.id, validation.reason)
                }

                is ChapterRevisionValidation.Valid -> {
                    // Completion and classification are one fenced transaction, so a completed revision
                    // can never be missing its comparison and the archive worker can never claim a
                    // revision whose duplication check has not run yet.
                    val completion =
                        store.markCompleteAndClassify(
                            claimed.id,
                            validation.pageCount,
                            validation.contentHash,
                            relativeDirectory,
                        )
                    if (completion != null) {
                        when (completion.outcome) {
                            ChapterRevisionClassificationOutcome.CONTINUE -> {
                                // the content is new, or there was nothing to compare against. When the
                                // whole-chapter digest already proved it differs, the page comparison is
                                // owed first and only that worker is woken.
                                if (completion.revision.visualAnalysisState == ChapterVisualAnalysisState.QUEUED) {
                                    onVisualAnalysisDue()
                                } else {
                                    onAcquired(claimed)
                                }
                            }

                            ChapterRevisionClassificationOutcome.UNCHANGED -> {
                                // byte-identical to what is already the active revision: it is terminal
                                // and must never be archived, so only its local copy is removed
                                discardUnchangedCandidate(completion.revision)
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChapterSourceException) {
            logger.debug(e) { "Chapter revision ${claimed.id} could not be retrieved" }
            store.markDownloadFailed(claimed.id, e.message ?: "source failure")
        } catch (e: ChapterIntegrityException) {
            logger.debug(e) { "Chapter revision ${claimed.id} is not a usable chapter" }
            store.markValidationFailed(claimed.id, e.message ?: "integrity failure")
        } catch (e: Exception) {
            logger.warn(e) { "Chapter revision ${claimed.id} failed to download" }
            store.markDownloadFailed(claimed.id, e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Removes the staged pages of a revision whose content is already the active revision's.
     *
     * The classification has already committed by the time this runs, so the files are provably dead
     * weight. The revision keeps the staged path as its pending-cleanup marker until the directory is
     * really gone, which is what makes the removal resumable after a crash instead of leaking it; a
     * removal that fails right now is deferred to a persisted retry instant so it cannot block the
     * revisions behind it.
     */
    private fun discardUnchangedCandidate(revision: ChapterRevisionDataClass) {
        val root = stagingRoot()
        val discarded =
            try {
                ChapterRevisionStaging.deleteCandidate(root, revision.candidateKey)
                store.markUnchangedStagingCleaned(revision.id)
            } catch (e: CancellationException) {
                // a shutdown is not a failed removal, so it must not be recorded as one
                throw e
            } catch (e: Exception) {
                // the staging path and the filesystem message are dropped: this root is where the
                // operator's own archive lives, so neither belongs in a shared log line
                logger.debug { "staged pages of unchanged revision ${revision.id} could not be removed" }
                false
            }

        if (!discarded) {
            store.deferUnchangedStagingCleanup(
                revision.id,
                cleanupRetrySeconds(),
            )
            // The sweep worker owns the removal backlog, and it may be sleeping until the next monthly
            // run. The retry is persisted, so waking it now is what makes the retry observable instead
            // of waiting for a wake that a long idle period would postpone indefinitely.
            onCleanupDeferred()
        }
    }
}

private fun ChapterRevisionDataClass.toSourceChapter() =
    SourceChapter(
        sourceId = sourceId,
        url = sourceChapterUrl,
        name = name,
        scanlator = scanlator,
        uploadDate = uploadDate,
        number = chapterNumber,
        memo = memo,
    )

/**
 * Sequential acquisition loop over the queued revision backlog.
 *
 * Concurrency is deliberately one, which is the global candidate download rate limit the archival
 * design relies on. Kept as a class so tests can drive it with a fake source.
 */
class ChapterRevisionAcquisitionLoop(
    private val store: ChapterRevisionStore,
    private val processor: ChapterRevisionAcquisitionProcessor,
    /**
     * Removes the staged pages of revisions whose classification proved them to be unchanged.
     *
     * It runs when the queue is empty, so it can never delay an acquisition, and it is the
     * restart-safe half of that cleanup: a revision is only unmarked once its files are really gone.
     */
    private val cleanupStaging: () -> Unit,
) {
    private val logger = KotlinLogging.logger {}

    private val worker =
        ChapterRevisionWorkerLoop(
            workerName = "chapter revision acquisition",
            beforeFirstDrain = {
                store.recoverInterrupted()
                // a shutdown can leave an unchanged revision whose staged pages were never removed
                cleanupStaging()
            },
            drainOnce = { drainOnce() },
        )

    /** Starts the loop. Repeated calls are ignored while it is already running. */
    fun start() = worker.start()

    fun stop() = worker.stop()

    /**
     * Records that queued work may exist. Safe to call from any thread and before [start]; the
     * signal is conflated so a wake up can never be lost.
     */
    fun notifyWorkAvailable() = worker.notifyWorkAvailable()

    /** Claims and processes one queued revision; returns false when the queue is empty. */
    suspend fun drainOnce(): Boolean {
        val claimed = store.claimNextQueued()
        if (claimed == null) {
            // the queue is empty, which is the only moment where discarding staged pages cannot delay
            // an acquisition
            cleanupStaging()
            return false
        }

        try {
            processor.process(claimed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // one broken candidate must never end the loop; its state is left mid flight so the
            // startup recovery picks it up again
            logger.error(e) { "Failed to acquire chapter revision ${claimed.id}" }
        }
        return true
    }
}
