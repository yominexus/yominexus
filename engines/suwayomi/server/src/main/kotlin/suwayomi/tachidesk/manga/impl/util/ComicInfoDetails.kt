package suwayomi.tachidesk.manga.impl.util

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.source.local.metadata.ComicInfo
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import suwayomi.tachidesk.manga.model.dataclass.ContentWarning
import suwayomi.tachidesk.manga.model.table.MangaTable
import suwayomi.tachidesk.manga.model.table.SourceTable
import suwayomi.tachidesk.manga.model.table.StubSourceTable

private const val ADULT_AGE_RATING = "Adults Only 18+"

/** Source languages that do not name one language, such as `all` and `other`, are not valid here. */
private val languageTag = Regex("[a-zA-Z]{2}(-[a-zA-Z0-9]+)*")

/**
 * Adds what the source knows beyond the chapter itself: the chapter and series pages, the language,
 * the page count, the release group and an adult rating for sources that only carry adult content.
 */
fun ComicInfo.withSourceDetails(
    manga: ResultRow,
    chapterUrl: String?,
    scanlator: String?,
    pageCount: Int?,
): ComicInfo {
    val sourceId = manga[MangaTable.sourceReference]
    val source = transaction { SourceTable.selectAll().where { SourceTable.id eq sourceId }.firstOrNull() }
    val stub = transaction { StubSourceTable.selectAll().where { StubSourceTable.id eq sourceId }.firstOrNull() }
    val name = source?.get(SourceTable.name) ?: stub?.get(StubSourceTable.name)
    val language = source?.get(SourceTable.lang) ?: stub?.get(StubSourceTable.lang)
    // the field holds several addresses separated by spaces
    val pages = listOfNotNull(chapterUrl, manga[MangaTable.realUrl]).filter { it.isNotBlank() }.distinct()

    return copy(
        web = pages.takeIf { it.isNotEmpty() }?.let { ComicInfo.Web(it.joinToString(" ")) },
        languageISO = language?.takeIf { languageTag.matches(it) }?.let { ComicInfo.LanguageISO(it) },
        ageRating =
            ComicInfo.AgeRating(ADULT_AGE_RATING).takeIf {
                source?.get(SourceTable.contentWarning) == ContentWarning.NSFW.ordinal
            },
        pageCount = pageCount?.takeIf { it > 0 }?.let { ComicInfo.PageCount(it) },
        scanInformation = scanlator?.takeIf { it.isNotBlank() }?.let { ComicInfo.ScanInformation(it) },
        notes = name?.let { ComicInfo.Notes("Source: $it") },
    )
}
