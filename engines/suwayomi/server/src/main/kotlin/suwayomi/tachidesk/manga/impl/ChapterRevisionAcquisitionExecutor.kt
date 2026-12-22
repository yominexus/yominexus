package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import suwayomi.tachidesk.server.ApplicationDirs
import suwayomi.tachidesk.server.serverConfig
import uy.kohesive.injekt.injectLazy
import yominexus.core.ChapterRevisionAcquisitionLoop
import yominexus.core.ChapterRevisionAcquisitionProcessor
import yominexus.core.ChapterRevisionDataClass
import yominexus.core.ChapterRevisionStaging
import java.io.File

/**
 * Single, global chapter revision acquisition worker.
 *
 * The queue is independent of the legacy download manager and of `autoDownloadNewChapters`.
 */
object ChapterRevisionAcquisitionExecutor {
    private val applicationDirs: ApplicationDirs by injectLazy()

    private val loop by lazy {
        ChapterRevisionAcquisitionLoop(
            store = ChapterRevision,
            processor =
                ChapterRevisionAcquisitionProcessor(
                    store = ChapterRevision,
                    source = SuwayomiChapterSource,
                    stagingRoot = { File(applicationDirs.archiveStagingRoot) },
                    onAcquired = { ChapterRevisionArchiveExecutor.notifyWorkAvailable() },
                    cleanupRetrySeconds = { serverConfig.chapterRevisionSweepRetrySeconds.value.toLong() },
                    onCleanupDeferred = { ChapterRevisionSweepExecutor.notifyWorkAvailable() },
                    onVisualAnalysisDue = { ChapterRevisionVisualAnalysisExecutor.notifyWorkAvailable() },
                ),
            cleanupStaging = { sweepCleanupUnchangedStaging(stagingRoot = File(applicationDirs.archiveStagingRoot)) },
        )
    }

    fun start() = loop.start()

    fun stop() = loop.stop()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /** Approves candidates, then wakes the worker only once the transition has been committed. */
    fun approve(ids: List<Int>): List<ChapterRevisionDataClass> {
        val approved = ChapterRevision.approve(ids)
        if (approved.isNotEmpty()) {
            notifyWorkAvailable()
        }
        return approved
    }

    /**
     * Re-queues failed candidates, preserving their attempt count.
     *
     * The staged content of the failed attempt is discarded so the next attempt downloads the pages
     * again instead of re-validating content that already failed.
     */
    fun retry(ids: List<Int>): List<ChapterRevisionDataClass> {
        val stagingRoot = File(applicationDirs.archiveStagingRoot)
        val retried =
            ChapterRevision.retry(ids) { revisions ->
                // Delete while the failed rows are locked and before QUEUED becomes visible. Otherwise
                // the worker could claim a retried row while its staging directory is being removed.
                revisions.forEach { ChapterRevisionStaging.deleteCandidate(stagingRoot, it.candidateKey) }
            }
        if (retried.isEmpty()) {
            return emptyList()
        }

        notifyWorkAvailable()
        return retried
    }
}
