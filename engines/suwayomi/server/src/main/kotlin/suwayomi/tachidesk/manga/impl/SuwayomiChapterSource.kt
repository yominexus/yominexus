package suwayomi.tachidesk.manga.impl

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.source.local.LocalSource
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import suwayomi.tachidesk.manga.impl.util.source.GetSource.getSourceOrNull
import yominexus.core.ChapterSource
import yominexus.core.ChapterSourceException
import yominexus.core.SourceChapter
import yominexus.core.SourcePage
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream

/**
 * Serves chapters from the installed Suwayomi extensions.
 *
 * Retrieval always goes through the source itself and never through the download helpers, so an
 * older legacy download of the same chapter can not be mistaken for the current source content.
 */
object SuwayomiChapterSource : ChapterSource {
    override suspend fun getPages(chapter: SourceChapter): List<SourcePage> {
        val source =
            chapter.sourceId?.let { getSourceOrNull(it) }
                ?: throw ChapterSourceException("Source ${chapter.sourceId} is not available")
        val pages = retrieve("the page list of ${chapter.url}") { source.getPageList(chapter.toSChapter()) }

        return pages.map { page ->
            SourcePage {
                retrieve("page ${page.index} of ${chapter.url}") {
                    when (source) {
                        is LocalSource -> openLocalPage(chapter, page)
                        is HttpSource -> openHttpPage(source, page)
                        else -> throw ChapterSourceException("Source ${source.id} does not serve pages")
                    }
                }
            }
        }
    }

    private inline fun <T> retrieve(
        what: String,
        block: () -> T,
    ): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChapterSourceException) {
            throw e
        } catch (e: Exception) {
            throw ChapterSourceException("Failed to fetch $what", e)
        }

    private fun SourceChapter.toSChapter(): SChapter =
        SChapter.create().also {
            it.url = url
            it.name = name
            it.scanlator = scanlator
            it.date_upload = uploadDate
            it.chapter_number = number
            it.memo = memo
        }

    private suspend fun openHttpPage(
        source: HttpSource,
        page: Page,
    ): InputStream {
        // extensions may only expose the real image url through a separate request
        if (page.imageUrl.isNullOrBlank()) {
            page.imageUrl = source.getImageUrl(page)
        }

        val response = source.getImage(page)
        // the page stream is only valid while the response is open, so closing it closes both
        return object : FilterInputStream(response.body.byteStream()) {
            override fun close() {
                super.close()
                response.close()
            }
        }
    }

    private fun openLocalPage(
        chapter: SourceChapter,
        page: Page,
    ): InputStream {
        // archive backed local chapters materialize their pages into the local source page cache
        LocalSource.pageCache[chapter.url]
            ?.getOrNull(page.index)
            ?.let { return it() }

        page.imageUrl?.takeIf { it.isNotBlank() }?.let { return FileInputStream(File(it)) }

        throw ChapterSourceException("Local page ${page.index} of ${chapter.url} is not available")
    }
}
