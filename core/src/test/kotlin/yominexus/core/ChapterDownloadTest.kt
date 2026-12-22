package yominexus.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ChapterDownloadTest {
    @TempDir
    lateinit var stagingRoot: File

    private val chapter = SourceChapter(1, "/chapter", "Chapter", null, 0, 1f, JsonObject(emptyMap()))
    private val key = "a".repeat(64)
    private val directory get() = ChapterRevisionStaging.directory(stagingRoot, key)

    private fun image(
        header: String,
        marker: Int = 0,
    ) = (header.toByteArray(Charsets.ISO_8859_1) + ByteArray(24) { marker.toByte() })

    private fun page(content: ByteArray) = SourcePage { content.inputStream() }

    private fun download(pages: List<SourcePage>) = runBlocking { ChapterSource { pages }.download(chapter, stagingRoot, key) }

    @Test
    fun `pages keep their order and are named after their format`() {
        val headers =
            mapOf(
                "\u00FF\u00D8\u00FF" to "jpg",
                "\u0089PNG" to "png",
                "GIF89a" to "gif",
                "RIFF0000WEBP" to "webp",
                "0000ftypavif" to "avif",
                "0000ftypheic" to "heif",
                "\u00FF\n" to "jxl",
                "\u0000\u0000\u0000\u000CJXL \r\n\u0087\n" to "jxl",
            )

        assertEquals(headers.size, download(headers.keys.map { page(image(it)) }))

        val expected = headers.values.mapIndexed { index, extension -> "0000${index + 1}.$extension" }
        assertEquals(expected, ChapterRevisionStaging.pageFiles(directory).map { it.name })
        assertTrue(ChapterRevisionStaging.validate(directory, headers.size) is ChapterRevisionValidation.Valid)
    }

    @Test
    fun `an interrupted download resumes with the missing pages`() {
        var firstPageRequests = 0
        val first =
            SourcePage {
                firstPageRequests++
                image("\u0089PNG", 1).inputStream()
            }

        assertThrows(ChapterSourceException::class.java) {
            download(listOf(first, SourcePage { throw ChapterSourceException("offline") }))
        }
        assertFalse(directory.exists())

        assertEquals(2, download(listOf(first, page(image("\u0089PNG", 2)))))
        assertEquals(1, firstPageRequests)
        assertTrue(ChapterRevisionStaging.validate(directory, 2) is ChapterRevisionValidation.Valid)
    }

    @Test
    fun `a chapter without pages is refused`() {
        assertThrows(ChapterIntegrityException::class.java) { download(emptyList()) }
    }

    @Test
    fun `a page that is not an image fails the validation`() {
        download(listOf(page("<html>".toByteArray())))

        assertTrue(ChapterRevisionStaging.validate(directory, 1) is ChapterRevisionValidation.Invalid)
    }
}
