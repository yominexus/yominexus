package yominexus.core

import java.io.File

/** Raised when the downloaded pages are not a usable chapter. */
class ChapterIntegrityException(
    message: String,
) : Exception(message)

/**
 * Downloads every page into the partial directory and publishes it with one atomic rename.
 *
 * Pages that were already downloaded are kept, so an interrupted attempt resumes instead of
 * restarting, and validation always sees a directory that is complete or absent. Returns the page
 * count the source reported.
 */
suspend fun ChapterSource.download(
    chapter: SourceChapter,
    stagingRoot: File,
    candidateKey: String,
): Int {
    val pages = getPages(chapter)
    if (pages.isEmpty()) {
        throw ChapterIntegrityException("chapter does not have any pages")
    }

    val partialDirectory = ChapterRevisionStaging.partialDirectory(stagingRoot, candidateKey)
    partialDirectory.mkdirs()
    ChapterRevisionStaging.clearTemporaryPages(partialDirectory)

    pages.forEachIndexed { index, page ->
        if (ChapterRevisionStaging.findPageFile(partialDirectory, index) == null) {
            page.open().use { ChapterRevisionStaging.writePage(partialDirectory, index, it) }
        }
    }

    ChapterRevisionStaging.publishCandidate(stagingRoot, candidateKey)
    return pages.size
}
