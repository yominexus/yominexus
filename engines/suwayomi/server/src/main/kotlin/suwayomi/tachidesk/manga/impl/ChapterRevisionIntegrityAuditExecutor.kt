package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import suwayomi.tachidesk.server.serverConfig
import yominexus.core.ArchiveIntegrityVerifier
import yominexus.core.ChapterRevisionIntegrityAuditLoop
import yominexus.core.ChapterRevisionIntegrityAuditProcessor
import yominexus.core.RcloneArchiveIntegrityVerifier

/**
 * Global entry point of the integrity audit worker and of its persisted schedule.
 *
 * The executor is what a settings change and a GraphQL mutation talk to, so nothing outside this file
 * has to know how the schedule is stored or how a revision is checked.
 */
object ChapterRevisionIntegrityAuditExecutor {
    private const val SECONDS_PER_DAY = 86_400L

    private val loop by lazy {
        ChapterRevisionIntegrityAuditLoop(
            store = ChapterRevisionIntegrityAudit,
            processor =
                ChapterRevisionIntegrityAuditProcessor(
                    verifier = { configuredVerifier() },
                    loadRevision = ChapterRevision::getRevision,
                ),
            enabled = { serverConfig.chapterIntegrityAuditEnabled.value },
            verifierConfigured = { ArchiveRemote.isConfigured },
            intervalSeconds = { intervalSeconds() },
            newestPerManga = { serverConfig.chapterIntegrityAuditRecentRevisions.value },
            deferSeconds = { serverConfig.chapterIntegrityAuditRetrySeconds.value.toLong() },
        )
    }

    private fun intervalSeconds(): Long = serverConfig.chapterIntegrityAuditIntervalDays.value.toLong() * SECONDS_PER_DAY

    internal fun configuredVerifier(): ArchiveIntegrityVerifier =
        ArchiveRemote.verifier()?.let { RcloneArchiveIntegrityVerifier(it) } ?: ArchiveIntegrityVerifier.NOT_CONFIGURED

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
        ChapterRevisionIntegrityAudit.ensureSchedule(intervalSeconds())
        ChapterRevisionIntegrityAudit.reschedule(intervalSeconds())
        notifyWorkAvailable()
    }
}
