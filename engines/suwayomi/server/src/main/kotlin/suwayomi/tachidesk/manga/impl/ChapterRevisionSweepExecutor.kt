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
import yominexus.core.ChapterRevisionSweepLoop
import yominexus.core.CleanupOutcome
import yominexus.core.UNCHANGED_CLEANUP_BATCH_SIZE
import yominexus.core.cleanupUnchangedStaging
import java.io.File
import java.time.Instant

/**
 * Global entry point of the sweep worker and of its persisted schedule.
 *
 * The executor is what a settings change and a GraphQL mutation talk to, so nothing outside this file
 * has to know how the schedule is stored.
 */
object ChapterRevisionSweepExecutor {
    private const val SECONDS_PER_DAY = 86_400L

    private val applicationDirs: ApplicationDirs by injectLazy()

    private val loop by lazy {
        ChapterRevisionSweepLoop(
            store = ChapterRevisionSweep,
            enabled = { serverConfig.chapterRevisionSweepEnabled.value },
            intervalSeconds = { intervalSeconds() },
            newestPerSeries = { serverConfig.chapterRevisionSweepNewestChapters.value },
            deferSeconds = { serverConfig.chapterRevisionSweepRetrySeconds.value.toLong() },
            cleanupUnchanged = { cleanupUnchangedStaging() },
            cleanupDueAt = { now -> ChapterRevision.nextUnchangedCleanupDueAt(now) },
        )
    }

    private fun intervalSeconds(): Long = serverConfig.chapterRevisionSweepIntervalDays.value.toLong() * SECONDS_PER_DAY

    fun start() = loop.start()

    fun stop() = loop.stop()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /**
     * Applies a settings change without a restart.
     *
     * A schedule that does not exist yet is created with the new interval, and an interval that got
     * shorter is pulled in immediately; the worker is then woken so the change is observable at once
     * instead of at the next due time.
     */
    fun configurationChanged() {
        ChapterRevisionSweep.ensureSchedule(intervalSeconds())
        ChapterRevisionSweep.reschedule(intervalSeconds())
        notifyWorkAvailable()
    }

    /**
     * Removes the staged pages of revisions that turned out to be byte-identical to the active one.
     *
     * The content of such a revision is already archived, so its local copy is dead weight - but it may
     * only be removed *after* the transaction that classified it committed. The staged path is the
     * pending-cleanup marker, so a crash in between is resumed here instead of leaking the files.
     */
    fun cleanupUnchangedStaging(
        limit: Int = UNCHANGED_CLEANUP_BATCH_SIZE,
        stagingRoot: File = File(applicationDirs.archiveStagingRoot),
        retrySeconds: Long = serverConfig.chapterRevisionSweepRetrySeconds.value.toLong(),
        now: Long = Instant.now().epochSecond,
    ): CleanupOutcome = cleanupUnchangedStaging(ChapterRevision, stagingRoot, retrySeconds, limit, now)
}
