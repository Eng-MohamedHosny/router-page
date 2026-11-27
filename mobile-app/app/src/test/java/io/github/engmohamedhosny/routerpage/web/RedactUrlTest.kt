package io.github.engmohamedhosny.routerpage.web

import org.junit.Assert.assertEquals
import org.junit.Test

class RedactUrlTest {
    @Test
    fun `user info, query and fragment never reach the log`() {
        assertEquals("http://192.168.1.1/a", redactUrl("http://admin:s3cret@192.168.1.1/a?sid=1#x"))
        assertEquals("http://192.168.1.1", redactUrl("http://admin:p@ss@192.168.1.1"))
        assertEquals("192.168.1.1/", redactUrl("admin:s3cret@192.168.1.1/"))
        assertEquals("https://192.168.1.1/mail/a@b", redactUrl("https://192.168.1.1/mail/a@b"))
    }
}
