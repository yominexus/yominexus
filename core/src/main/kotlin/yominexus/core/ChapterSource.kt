package yominexus.core

import kotlinx.serialization.json.JsonObject
import java.io.InputStream

/** A chapter as its source identifies it, without reference to any database. */
data class SourceChapter(
    val sourceId: Long?,
    val url: String,
    val name: String,
    val scanlator: String?,
    val uploadDate: Long,
    val number: Float,
    val memo: JsonObject,
)

/** One page of a chapter. Nothing is requested before [open] is called. */
fun interface SourcePage {
    suspend fun open(): InputStream
}

/** Serves the current content of a chapter, never an earlier download of it. */
fun interface ChapterSource {
    /** The pages in reading order. */
    suspend fun getPages(chapter: SourceChapter): List<SourcePage>
}

/** Raised when a chapter cannot be retrieved from its source. */
class ChapterSourceException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
