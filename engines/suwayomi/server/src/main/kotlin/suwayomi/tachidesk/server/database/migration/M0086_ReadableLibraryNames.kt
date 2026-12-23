package suwayomi.tachidesk.server.database.migration

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import de.neonew.exposed.migrations.helpers.SQLMigration

// Publishes active chapters again that still use the `library/manga-<id>/<key>.cbz` layout. The
// publication worker writes them under a readable name and then removes the old copy.
@Suppress("ClassName", "unused")
class M0086_ReadableLibraryNames : SQLMigration() {
    // language=sql
    override val sql: String =
        """
        UPDATE chapterrevision SET publication_state = 'NOT_PUBLISHED'
        WHERE active_chapter_key IS NOT NULL
          AND publication_state = 'PUBLISHED'
          AND active_cbz_path LIKE 'library/manga-%';
        """.trimIndent()
}
