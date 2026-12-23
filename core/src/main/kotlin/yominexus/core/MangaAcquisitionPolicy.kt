package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

/**
 * Per-series archival acquisition policy.
 *
 * [AUTO] acquires and archives chapters without manual approval.
 * [MANUAL] keeps discovering chapters but requires explicit approval before anything is acquired.
 * [PAUSED] performs no automatic update checking or acquisition for the series.
 */
enum class MangaAcquisitionPolicy {
    AUTO,
    MANUAL,
    PAUSED,
}
