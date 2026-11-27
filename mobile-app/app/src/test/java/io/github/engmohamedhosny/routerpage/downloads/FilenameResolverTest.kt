package io.github.engmohamedhosny.routerpage.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameResolverTest {

    // ------------------------------------------------------------------ RFC 6266 / 5987 parsing

    @Test
    fun `parses quoted and unquoted Content-Disposition filenames`() {
        assertEquals(
            "config.bin",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="config.bin""""),
        )
        assertEquals(
            "backup.cfg",
            FilenameResolver.resolve(contentDisposition = "attachment; filename=backup.cfg"),
        )
        assertEquals(
            "a;b.cfg",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="a;b.cfg"; size=42"""),
        )
        assertEquals(
            "a_b.bin",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="a\"b.bin""""),
        )
        assertEquals(
            "c.bin",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="a\"b\\c.bin""""),
        )
    }

    @Test
    fun `prefers RFC 5987 filename-star UTF-8 over fallback filename`() {
        val header = """attachment; filename="fallback.cfg"; filename*=UTF-8''router%20backup%20%281%29.cfg"""
        assertEquals("router backup (1).cfg", FilenameResolver.resolve(contentDisposition = header))

        val unicodeHeader = """attachment; filename="old.bin"; FILENAME*=utf-8'ar'%D9%86%D8%B3%D8%AE%D8%A9.bin"""
        assertEquals("نسخة.bin", FilenameResolver.resolve(contentDisposition = unicodeHeader))

        // Tolerates accidentally quoted filename* values.
        val quotedExt = """attachment; filename*="UTF-8''hg531%20config.xml""""
        assertEquals("hg531 config.xml", FilenameResolver.resolve(contentDisposition = quotedExt))
    }

    @Test
    fun `decodes RFC 5987 ISO-8859-1 and raw legacy header bytes`() {
        val rfc5987Latin1 = "attachment; filename*=ISO-8859-1'fr'caf%E9.cfg"
        assertEquals("café.cfg", FilenameResolver.resolve(contentDisposition = rfc5987Latin1))

        // Raw ISO-8859-1 byte 0xE9 read by HttpHead as '\u00E9'.
        val rawLatin1 = "attachment; filename=\"caf\u00E9.bin\""
        assertEquals("café.bin", FilenameResolver.resolve(contentDisposition = rawLatin1))

        // Raw UTF-8 bytes (0xC3 0xA9) read through ISO-8859-1 HttpHead as "\u00C3\u00A9".
        val rawUtf8Mojibake = "attachment; filename=\"caf\u00C3\u00A9.bin\""
        assertEquals("café.bin", FilenameResolver.resolve(contentDisposition = rawUtf8Mojibake))
    }

    // ------------------------------------------------------------------ Sanitization & security

    @Test
    fun `strips directory traversal, control characters, and bidi override spoofing`() {
        assertEquals(
            "passwd",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="../../etc/passwd""""),
        )
        assertEquals(
            "system.ini",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="C:\Windows\system.ini""""),
        )
        assertEquals(
            "configgpj.exe",
            FilenameResolver.resolve(contentDisposition = "attachment; filename=\"config\u202Egpj.exe\""),
        )
        assertEquals(
            "hidden.cfg",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="...hidden.cfg""""),
        )
        assertEquals(
            "router_cfg_1_.bin",
            FilenameResolver.resolve(contentDisposition = """attachment; filename="router:cfg*1?.bin""""),
        )
        assertNull(FilenameResolver.sanitize(".."))
        assertNull(FilenameResolver.sanitize("."))
        assertNull(FilenameResolver.sanitize("   \u0000\r\n  "))
    }

    @Test
    fun `truncates very long filenames while preserving extension`() {
        val longName = "a".repeat(200) + ".cfg"
        val resolved = FilenameResolver.resolve(contentDisposition = """attachment; filename="$longName"""")

        assertTrue("length=${resolved.length}", resolved.length <= FilenameResolver.MAX_FILENAME_LENGTH)
        assertTrue(resolved.endsWith(".cfg"))
    }

    // ------------------------------------------------------------------ MIME & URL fallbacks

    @Test
    fun `falls back to URL path and appends extension from MIME type when missing`() {
        assertEquals(
            "romfile.cfg",
            FilenameResolver.resolve(
                contentDisposition = null,
                url = "https://192.168.1.250/cgi-bin/romfile.cfg?session=abc#top",
                mimeType = "application/octet-stream",
            ),
        )
        assertEquals(
            "export.xml",
            FilenameResolver.resolve(
                contentDisposition = null,
                url = "http://192.168.1.1/cgi-bin/export?fmt=1",
                mimeType = "text/xml; charset=utf-8",
            ),
        )
        assertEquals(
            "download.bin",
            FilenameResolver.resolve(
                contentDisposition = null,
                url = "http://192.168.1.1/",
                mimeType = "application/octet-stream",
            ),
        )
        assertEquals(
            "router config.bin",
            FilenameResolver.resolve(
                contentDisposition = null,
                url = "http://192.168.1.1/files/router%20config",
                mimeType = "application/octet-stream",
            ),
        )
    }

    @Test
    fun `SafSaveHelper planSave normalizes MIME and resolves concrete type`() {
        val spec = SafSaveHelper.planSave(
            contentDisposition = """attachment; filename="hg531_backup.xml"""",
            url = "https://192.168.1.250/backup",
            mimeType = "text/xml; charset=ISO-8859-1",
        )
        assertEquals("hg531_backup.xml", spec.filename)
        assertEquals("text/xml", spec.mimeType)

        // Wildcard MIME falls back to concrete type inferred from filename or octet-stream.
        val wildcard = SafSaveHelper.planSave(
            contentDisposition = """attachment; filename="config.bin"""",
            url = "https://192.168.1.250/backup",
            mimeType = "*/*",
        )
        assertEquals("config.bin", wildcard.filename)
        assertEquals("application/octet-stream", wildcard.mimeType)
    }

    // ------------------------------------------------------------------ FileUploadHelper specs

    @Test
    fun `FileChooserSpec widens router binary extensions to wildcard and keeps concrete MIME lists`() {
        // Custom router extensions (.bin, .cfg, .rom) must widen to */* so Android SAF never grays them out.
        val routerBackup = FileChooserSpec.fromAcceptTypes(arrayOf(".bin,.cfg,.rom"), allowMultiple = false)
        assertEquals("*/*", routerBackup.primaryMimeType)
        assertTrue(routerBackup.extraMimeTypes.isEmpty())
        assertFalse(routerBackup.allowMultiple)

        // Single concrete MIME type.
        val xmlOnly = FileChooserSpec.fromAcceptTypes(arrayOf(".xml"), allowMultiple = false)
        assertEquals("application/xml", xmlOnly.primaryMimeType)
        assertTrue(xmlOnly.extraMimeTypes.isEmpty())

        // Multiple concrete MIME types -> */* + EXTRA_MIME_TYPES + multiple flag.
        val multi = FileChooserSpec.fromAcceptTypes(arrayOf("image/png", "text/plain, application/pdf"), allowMultiple = true)
        assertEquals("*/*", multi.primaryMimeType)
        assertEquals(listOf("image/png", "text/plain", "application/pdf"), multi.extraMimeTypes)
        assertTrue(multi.allowMultiple)

        // Empty or blank acceptTypes -> */*.
        val empty = FileChooserSpec.fromAcceptTypes(arrayOf(""), allowMultiple = false)
        assertEquals("*/*", empty.primaryMimeType)
        assertTrue(empty.extraMimeTypes.isEmpty())
    }

    @Test
    fun `FileUploadHelper parseResult handles cancel, single, and clipData multi-selection`() {
        assertNull(FileUploadHelper.parseResult(isOk = false, singleUri = null, clipUris = emptyList()))
        assertNull(FileUploadHelper.parseResult(isOk = true, singleUri = null, clipUris = emptyList()))
        assertNull(FileUploadHelper.parseResult(isOk = true, singleUri = null, clipUris = listOf(null)))
    }
}
