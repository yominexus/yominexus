package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.source.local.metadata.ComicInfo
import nl.adaptivity.xmlutil.serialization.XML
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import suwayomi.tachidesk.manga.impl.util.getComicInfo
import suwayomi.tachidesk.manga.impl.util.source.GetSource
import suwayomi.tachidesk.manga.impl.util.withSourceDetails
import suwayomi.tachidesk.manga.model.table.ChapterTable
import suwayomi.tachidesk.manga.model.table.MangaTable
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import xyz.nulldev.androidcompat.util.SafePath
import yominexus.core.ChapterLibraryCatalog
import yominexus.core.ChapterLibraryEntry
import yominexus.core.ChapterRevisionDataClass

/** Names archived chapters like downloaded ones: `<source>/<series>/<scanlator>_<chapter>`. */
object SuwayomiChapterLibrary : ChapterLibraryCatalog {
    override suspend fun entryFor(revision: ChapterRevisionDataClass): ChapterLibraryEntry {
        val mangaId = requireNotNull(revision.mangaId) { "revision ${revision.id} has no manga" }
        val manga = transaction { MangaTable.selectAll().where { MangaTable.id eq mangaId }.first() }
        val source = GetSource.getSourceOrStub(manga[MangaTable.sourceReference]).toString()
        val chapter = revision.scanlator?.let { "${it}_${revision.name}" } ?: revision.name

        return ChapterLibraryEntry(
            series = "${SafePath.buildValidFilename(source)}/${SafePath.buildValidFilename(manga[MangaTable.title])}",
            chapter = SafePath.buildValidFilename(chapter),
            comicInfo = Injekt.get<XML>().encodeToString(ComicInfo.serializer(), comicInfoOf(manga, revision)).toByteArray(),
        )
    }

    /** Describes the archived revision itself: the source may have changed or removed its chapter since. */
    private fun comicInfoOf(
        manga: ResultRow,
        revision: ChapterRevisionDataClass,
    ): ComicInfo {
        val chapter =
            ResultRow.createAndFillValues(
                mapOf(
                    ChapterTable.name to revision.name,
                    ChapterTable.date_upload to revision.uploadDate,
                    ChapterTable.chapter_number to revision.chapterNumber,
                    ChapterTable.scanlator to revision.scanlator,
                ),
            )
        val url =
            revision.chapterId?.let { chapterId ->
                transaction {
                    ChapterTable
                        .select(ChapterTable.realUrl)
                        .where { ChapterTable.id eq chapterId }
                        .firstOrNull()
                        ?.get(ChapterTable.realUrl)
                }
            }
        val info =
            getComicInfo(manga, chapter, url.orEmpty())
                .withSourceDetails(manga, url, revision.scanlator, revision.pageCount)
        val dated = revision.uploadDate > 0
        return info.copy(
            day = info.day.takeIf { dated },
            month = info.month.takeIf { dated },
            year = info.year.takeIf { dated },
        )
    }
}
