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
import yominexus.core.ArchiveCommitVerifier
import yominexus.core.ChapterRevisionArchiveVerificationLoop
import yominexus.core.ChapterRevisionArchiveVerificationProcessor
import yominexus.core.verificationLeaseSeconds
import java.io.File

/**
 * Single, global remote durability verification worker.
 *
 * It is only active when an rclone remote is configured. Without one, revisions legitimately stay
 * `REMOTE_PENDING` and no external process is ever spawned.
 */
object ChapterRevisionArchiveVerificationExecutor {
    private val applicationDirs: ApplicationDirs by injectLazy()

    private val loop by lazy {
        ChapterRevisionArchiveVerificationLoop(
            store = ChapterRevision,
            processor =
                ChapterRevisionArchiveVerificationProcessor(
                    store = ChapterRevision,
                    stagingRoot = { File(applicationDirs.archiveStagingRoot) },
                    verifier = { ArchiveRemote.verifier() ?: ArchiveCommitVerifier.NOT_CONFIGURED },
                    onActivated = { ChapterRevisionPublicationExecutor.notifyWorkAvailable() },
                ),
            enabled = { ArchiveRemote.isConfigured },
            retryIntervalSeconds = { serverConfig.archiveVerificationRetrySeconds.value.toLong() },
            leaseSeconds = {
                verificationLeaseSeconds(
                    retryIntervalSeconds = serverConfig.archiveVerificationRetrySeconds.value.toLong(),
                    commandTimeoutSeconds = serverConfig.archiveVerificationTimeoutSeconds.value.toLong(),
                )
            },
        )
    }

    fun start() = loop.start()

    fun stop() = loop.stop()

    fun notifyWorkAvailable() = loop.notifyWorkAvailable()

    /**
     * Called when the remote verification configuration changed.
     *
     * The verifier is inert while no remote is configured; waking it lets it claim the revisions that
     * were already due, without a restart.
     */
    fun configurationChanged() = loop.notifyWorkAvailable()
}
