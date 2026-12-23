package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import suwayomi.tachidesk.server.ApplicationDirs
import uy.kohesive.injekt.injectLazy
import yominexus.core.ChapterRevisionDataClass
import yominexus.core.ChapterRevisionPublicationLoop
import yominexus.core.ChapterRevisionPublicationProcessor
import java.io.File

/**
 * Single, global active-library publication worker.
 *
 * It is deliberately separate from the archive commit and the remote verifier: publication only
 * reacts to an already confirmed revision, and a failure here never changes how a chapter was
 * acquired or archived.
 */
object ChapterRevisionPublicationExecutor {
    private val applicationDirs: ApplicationDirs by injectLazy()

    private val loop by lazy {
        ChapterRevisionPublicationLoop(
            store = ChapterRevision,
            events = ChapterRevisionPublicationEvents,
            processor =
                ChapterRevisionPublicationProcessor(
                    store = ChapterRevision,
                    events = ChapterRevisionPublicationEvents,
                    archiveRoot = { File(applicationDirs.archiveRoot) },
                    catalog = SuwayomiChapterLibrary,
                    onPublished = { revision -> ChapterRevisionRetentionExecutor.requestIdentity(revision.chapterKey) },
                ),
        )
    }

    fun start() = loop.start()

    fun stop() = loop.stop()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /**
     * Requeues revisions whose publication failed, preserving their attempt count.
     *
     * The published copy is left alone on purpose: it is still the active content of that chapter, and
     * the retry replaces it atomically once the new revision can be written.
     */
    fun retry(ids: List<Int>): List<ChapterRevisionDataClass> {
        val retried = ChapterRevision.retryPublications(ids)
        if (retried.isEmpty()) {
            return emptyList()
        }

        notifyWorkAvailable()
        return retried
    }
}
