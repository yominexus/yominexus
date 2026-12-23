package yominexus.core

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import java.io.File
import java.io.IOException

/**
 * How a chapter is named and described in the archive's `library/` view.
 *
 * [series] and [chapter] must already be valid file names; [series] may contain `/` for a parent folder.
 */
class ChapterLibraryEntry(
    val series: String,
    val chapter: String,
    val comicInfo: ByteArray,
)

/** Supplies the names and metadata only the engine knows. */
fun interface ChapterLibraryCatalog {
    suspend fun entryFor(revision: ChapterRevisionDataClass): ChapterLibraryEntry
}

/**
 * Layout of the active library view inside the archive root.
 *
 * Only the active revision of a chapter is copied here, so a library server such as Komga sees one
 * file per chapter. Names come from the series and chapter titles when a chapter is first published
 * and then stay: a later rename must not split a series or lose its reading progress.
 */
object ChapterRevisionLibrary {
    /** sub-directory of the archive root that holds the active, reader-visible copies */
    const val ROOT_DIR_NAME = "library"

    private const val KEY_SUFFIX_LENGTH = 8

    /** `library/manga-<id>/<chapter key>.cbz`, the layout used before names were readable */
    private val legacyPath = Regex("$ROOT_DIR_NAME/manga-[0-9]+/[0-9a-f]{64}[.]cbz")

    fun isLegacyPath(path: String): Boolean = legacyPath.matches(path)

    /**
     * Picks the path of a chapter.
     *
     * [knownPaths] holds the paths already given to chapters of the same series, by chapter key.
     * [isTaken] tells whether another chapter owns a path, in which case part of the key is added.
     */
    fun relativeCbzPath(
        chapterKey: String,
        entry: ChapterLibraryEntry,
        knownPaths: Map<String, Set<String>>,
        isTaken: (String) -> Boolean,
    ): String {
        knownPaths[chapterKey]?.firstOrNull { !isLegacyPath(it) }?.let { return it }

        val folder =
            knownPaths.values
                .asSequence()
                .flatten()
                .firstOrNull { !isLegacyPath(it) }
                ?.substringBeforeLast('/')
                ?: "$ROOT_DIR_NAME/${entry.series}"
        val path = "$folder/${entry.chapter}.cbz"
        return if (isTaken(path)) "$folder/${entry.chapter} [${chapterKey.take(KEY_SUFFIX_LENGTH)}].cbz" else path
    }

    /** Removes a copy that was published under another path, and its folder once that is empty. */
    fun deleteCopy(
        archiveRoot: File,
        relativePath: String,
    ) {
        val file = File(archiveRoot, relativePath)
        if (file.exists() && !file.delete() && file.exists()) {
            throw IOException("Failed to remove the previous library copy: ${file.path}")
        }
        file.parentFile?.takeIf { it.list()?.isEmpty() == true }?.delete()
    }
}
