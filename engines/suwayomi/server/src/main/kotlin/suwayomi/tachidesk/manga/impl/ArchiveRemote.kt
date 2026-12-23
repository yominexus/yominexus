package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import suwayomi.tachidesk.server.serverConfig
import yominexus.core.RcloneArchiveCommitVerifier
import kotlin.time.Duration.Companion.seconds

/** The configured archive remote, shared by everything that asks it about archived files. */
object ArchiveRemote {
    val isConfigured: Boolean get() = serverConfig.archiveRcloneRemote.value.isNotBlank()

    /** Built from the current settings on every call, or null while no remote is configured. */
    fun verifier(): RcloneArchiveCommitVerifier? {
        if (!isConfigured) return null

        return RcloneArchiveCommitVerifier(
            executable = serverConfig.archiveRcloneExecutable.value,
            remoteRoot = serverConfig.archiveRcloneRemote.value,
            timeout = serverConfig.archiveVerificationTimeoutSeconds.value.seconds,
        )
    }
}
