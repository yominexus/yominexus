package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import suwayomi.tachidesk.server.ApplicationDirs
import uy.kohesive.injekt.injectLazy
import yominexus.core.ChapterRevisionArchiveArtifacts
import yominexus.core.ChapterRevisionArchiveLoop
import yominexus.core.ChapterRevisionArchiveProcessor
import yominexus.core.ChapterRevisionDataClass
import java.io.File

/**
 * Single, global chapter revision archive worker.
 *
 * It never confirms remote durability itself: revisions that reached REMOTE_PENDING are handed to
 * [ChapterRevisionArchiveVerificationExecutor]. The downloaded pages and the locally built artifacts
 * of a pending revision are retained until that separate worker confirms durability.
 */
object ChapterRevisionArchiveExecutor {
    private val applicationDirs: ApplicationDirs by injectLazy()

    private val loop by lazy {
        ChapterRevisionArchiveLoop(
            store = ChapterRevision,
            processor =
                ChapterRevisionArchiveProcessor(
                    store = ChapterRevision,
                    stagingRoot = { File(applicationDirs.archiveStagingRoot) },
                    archiveRoot = { File(applicationDirs.archiveRoot) },
                    onVerificationDue = { ChapterRevisionArchiveVerificationExecutor.notifyWorkAvailable() },
                ),
        )
    }

    fun start() = loop.start()

    fun stop() = loop.stop()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /**
     * Requeues revisions whose archive commit failed.
     *
     * Both the archived copies and the locally built artifacts of the failed attempt are removed
     * while the rows are locked and before `NOT_COMMITTED` becomes visible, so the worker can never
     * publish into a directory that is being removed. The downloaded pages are deliberately
     * preserved so a retry does not have to download the chapter again.
     */
    fun retry(ids: List<Int>): List<ChapterRevisionDataClass> {
        val stagingRoot = File(applicationDirs.archiveStagingRoot)
        val archiveRoot = File(applicationDirs.archiveRoot)
        val retried =
            ChapterRevision.retryArchive(ids) { revisions ->
                revisions.forEach { revision ->
                    ChapterRevisionArchiveArtifacts.deleteArtifacts(stagingRoot, archiveRoot, revision.candidateKey)
                }
            }
        if (retried.isEmpty()) {
            return emptyList()
        }

        notifyWorkAvailable()
        return retried
    }
}
