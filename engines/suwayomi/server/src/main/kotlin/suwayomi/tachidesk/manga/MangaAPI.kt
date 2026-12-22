package suwayomi.tachidesk.manga

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import io.javalin.apibuilder.ApiBuilder.get
import io.javalin.apibuilder.ApiBuilder.head
import io.javalin.apibuilder.ApiBuilder.path
import suwayomi.tachidesk.manga.controller.ChapterRevisionController
import suwayomi.tachidesk.manga.controller.ExtensionController
import suwayomi.tachidesk.manga.controller.MangaController
import suwayomi.tachidesk.manga.controller.TrackController

object MangaAPI {
    fun defineEndpoints() {
        path("extension") {
            get("icon/{pkgName}", ExtensionController.icon)
        }

        path("manga") {
            get("{mangaId}/thumbnail", MangaController.thumbnail)

            get("{mangaId}/chapter/{chapterIndex}/page/{index}", MangaController.pageRetrieve)
        }

        path("chapter") {
            get("{chapterId}/download", MangaController.downloadChapter)
            head("{chapterId}/download", MangaController.downloadChapter)
        }

        // YN -->
        path("archive") {
            path("revisions") {
                // the previews of one aligned row of a revision comparison; addressed by identity only
                get("{revisionId}/comparison/{ordinal}/{side}/thumbnail", ChapterRevisionController.comparisonThumbnail)
                get("{revisionId}/comparison/{ordinal}/{side}/page", ChapterRevisionController.comparisonPage)

                // the archived CBZ of one accepted revision: a GET is either redirected to a short-lived
                // location on the configured storage or answered with the archived bytes themselves, and
                // a HEAD reports the same metadata without one
                get("{revisionId}/download", ChapterRevisionController.download)
                head("{revisionId}/download", ChapterRevisionController.download)
            }
        }
        // YN <--

        path("track") {
            get("{trackerId}/thumbnail", TrackController.thumbnail)
        }
    }
}
