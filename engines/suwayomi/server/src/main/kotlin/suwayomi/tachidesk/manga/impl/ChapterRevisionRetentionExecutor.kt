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
import yominexus.core.ArchiveDeletionVerifier
import yominexus.core.ChapterRevisionDataClass
import yominexus.core.ChapterRevisionRetentionLoop
import yominexus.core.ChapterRevisionRetentionProcessor
import yominexus.core.RcloneArchiveCommitVerifier
import yominexus.core.verificationLeaseSeconds
import java.io.File
import kotlin.time.Duration.Companion.seconds

/**
 * Single, global accepted-revision retention worker.
 *
 * Pruning through the mounted archive happens even without a configured remote, but no revision is
 * ever reported as PRUNED until a verifier confirmed its absence directly against that remote.
 */
object ChapterRevisionRetentionExecutor {
    private val applicationDirs: ApplicationDirs by injectLazy()

    private val loop by lazy {
        ChapterRevisionRetentionLoop(
            store = ChapterRevision,
            processor =
                ChapterRevisionRetentionProcessor(
                    store = ChapterRevision,
                    archiveRoot = { File(applicationDirs.archiveRoot) },
                    verifier = { configuredAbsenceVerifier() },
                    retryIntervalSeconds = { serverConfig.archiveVerificationRetrySeconds.value.toLong() },
                    leaseSeconds = {
                        verificationLeaseSeconds(
                            retryIntervalSeconds = serverConfig.archiveVerificationRetrySeconds.value.toLong(),
                            commandTimeoutSeconds = serverConfig.archiveVerificationTimeoutSeconds.value.toLong(),
                        )
                    },
                ),
        )
    }

    private fun configuredAbsenceVerifier(): ArchiveDeletionVerifier {
        val remote = serverConfig.archiveRcloneRemote.value
        if (remote.isBlank()) {
            return ArchiveDeletionVerifier.NOT_CONFIGURED
        }

        val verifier =
            RcloneArchiveCommitVerifier(
                executable = serverConfig.archiveRcloneExecutable.value,
                remoteRoot = remote,
                timeout = serverConfig.archiveVerificationTimeoutSeconds.value.seconds,
            )

        return ArchiveDeletionVerifier { artifact -> verifier.verifyAbsent(artifact) }
    }

    fun start() = loop.start()

    fun stop() = loop.stop()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /** Reconciles exactly one chapter identity, which is what a review decision changes. */
    fun requestIdentity(chapterKey: String) = loop.requestIdentity(chapterKey)

    /** Reconciles every published chapter identity, which is what a policy change needs. */
    fun requestSweep() = loop.requestSweep()

    /** Reconciles only the published identities of the given series, which is what a per-series override needs. */
    fun requestMangas(mangaIds: List<Int>) = loop.requestMangas(mangaIds)

    /**
     * Called when the remote verification configuration changed.
     *
     * It schedules the deletions that were left unschedulable while no remote was configured and
     * wakes the worker, so a newly configured remote is picked up without a restart.
     */
    fun configurationChanged() = loop.configurationChanged()

    /**
     * Requeues revisions whose pruning failed, preserving their attempt count.
     *
     * A pruned revision is never requeued: its payload is gone for good and can only come back by
     * being acquired again.
     */
    fun retry(ids: List<Int>): List<ChapterRevisionDataClass> {
        val retried = ChapterRevision.retryPruning(ids)
        if (retried.isEmpty()) {
            return emptyList()
        }

        notifyWorkAvailable()
        return retried
    }
}
