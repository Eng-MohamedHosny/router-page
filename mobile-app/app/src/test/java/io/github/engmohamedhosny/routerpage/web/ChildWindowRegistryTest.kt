package io.github.engmohamedhosny.routerpage.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildWindowRegistryTest {

    @Test
    fun `enforces cap of two open child windows and frees slots on close`() {
        val registry = ChildWindowRegistry<String>(maxOpen = 2)

        assertTrue(registry.canOpen())
        assertTrue(registry.add("child-1"))
        assertTrue(registry.add("child-2"))
        assertFalse(registry.canOpen())
        assertFalse(registry.add("child-3"))
        assertEquals(2, registry.count)

        assertTrue(registry.remove("child-1"))
        assertFalse(registry.remove("child-1")) // idempotent
        assertEquals(1, registry.count)
        assertTrue(registry.canOpen())

        assertTrue(registry.add("child-3"))
        assertEquals(2, registry.count)

        assertEquals("child-2", registry.removeFirst { it == "child-2" })
        assertNull(registry.removeFirst { it == "child-2" })
        assertEquals(1, registry.count)

        val drained = registry.drainAll()
        assertEquals(listOf("child-3"), drained)
        assertEquals(0, registry.count)
    }
}
