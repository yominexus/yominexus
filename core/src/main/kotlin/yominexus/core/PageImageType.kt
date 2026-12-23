package yominexus.core

import java.io.File
import java.io.InputStream

/** Image formats a page may have, recognized by the first bytes of the file. */
internal enum class PageImageType(
    val extension: String,
    private vararg val signatures: Signature,
) {
    JPEG("jpg", Signature("\u00FF\u00D8\u00FF")),
    PNG("png", Signature("\u0089PNG")),
    GIF("gif", Signature("GIF8")),
    WEBP("webp", Signature("RIFF")),
    AVIF("avif", Signature("ftypavif", 4), Signature("ftypavis", 4)),
    HEIF("heif", *listOf("heic", "mif1", "msf1", "heis", "hevc").map { Signature("ftyp$it", 4) }.toTypedArray()),
    JXL("jxl", Signature("\u00FF\n"), Signature("\u0000\u0000\u0000\u000CJXL \r\n\u0087\n")),
    ;

    val mime: String get() = if (this == JPEG) "image/jpeg" else "image/$extension"

    class Signature(
        text: String,
        private val offset: Int = 0,
    ) {
        private val bytes = text.toByteArray(Charsets.ISO_8859_1)

        fun matches(header: ByteArray): Boolean = bytes.indices.all { header.getOrNull(offset + it) == bytes[it] }
    }

    companion object {
        private const val HEADER_SIZE = 12

        fun of(file: File): PageImageType? {
            val header = file.inputStream().use { it.readNBytes(HEADER_SIZE) }
            return of(header)
        }

        /** Peeks at the start of [stream], which has to support marks, and rewinds it. */
        fun of(stream: InputStream): PageImageType? {
            stream.mark(HEADER_SIZE)
            return of(stream.readNBytes(HEADER_SIZE)).also { stream.reset() }
        }

        private fun of(header: ByteArray): PageImageType? = entries.firstOrNull { type -> type.signatures.any { it.matches(header) } }
    }
}
