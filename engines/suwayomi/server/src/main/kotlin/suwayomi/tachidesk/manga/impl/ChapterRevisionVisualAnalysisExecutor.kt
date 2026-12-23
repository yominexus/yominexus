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
import yominexus.core.ChapterRevisionDataClass
import yominexus.core.ChapterRevisionVisualAnalysisLoop
import yominexus.core.ChapterRevisionVisualAnalysisProcessor
import java.io.File

/** Single, global chapter revision visual analysis worker. */
object ChapterRevisionVisualAnalysisExecutor {
    private val applicationDirs: ApplicationDirs by injectLazy()

    private val loop: ChapterRevisionVisualAnalysisLoop by lazy {
        ChapterRevisionVisualAnalysisLoop(
            store = ChapterRevisionComparisonStore,
            processor =
                ChapterRevisionVisualAnalysisProcessor(
                    store = ChapterRevisionComparisonStore,
                    loadRevision = ChapterRevision::getRevision,
                    onAnalysisDue = { notifyWorkAvailable() },
                    stagingRoot = { File(applicationDirs.archiveStagingRoot) },
                    archiveRoot = { File(applicationDirs.archiveRoot) },
                    hammingThreshold = { serverConfig.chapterRevisionVisualHashThreshold.value },
                    autoDismissVisuallyEquivalent = { serverConfig.chapterRevisionAutoDismissVisuallyEquivalent.value },
                    thumbnailMaxDimension = { serverConfig.chapterRevisionThumbnailMaxDimension.value },
                    retryIntervalSeconds = { serverConfig.chapterRevisionVisualAnalysisRetrySeconds.value.toLong() },
                    maxAttempts = { serverConfig.chapterRevisionVisualAnalysisMaxAttempts.value },
                    onArchiveDue = { ChapterRevisionArchiveExecutor.notifyWorkAvailable() },
                    onCleanupDue = { ChapterRevisionSweepExecutor.notifyWorkAvailable() },
                ),
            stagingRoot = { File(applicationDirs.archiveStagingRoot) },
            retryIntervalSeconds = { serverConfig.chapterRevisionVisualAnalysisRetrySeconds.value.toLong() },
            maxAttempts = { serverConfig.chapterRevisionVisualAnalysisMaxAttempts.value },
            onArchiveDue = { ChapterRevisionArchiveExecutor.notifyWorkAvailable() },
        )
    }

    fun start() = loop.start()

    fun stop() = loop.stop()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /** Re-queues analyses an operator asked for again, then wakes the worker. */
    fun retry(ids: List<Int>): List<ChapterRevisionDataClass> {
        val retried = ChapterRevisionComparisonStore.retry(ids)
        if (retried.isNotEmpty()) {
            notifyWorkAvailable()
        }
        return retried
    }
}
