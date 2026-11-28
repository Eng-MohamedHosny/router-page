package io.github.engmohamedhosny.routerpage.session

import io.github.engmohamedhosny.routerpage.signin.FakeKeys
import io.github.engmohamedhosny.routerpage.signin.RouterRepository
import io.github.engmohamedhosny.routerpage.signin.SaveResult
import io.github.engmohamedhosny.routerpage.signin.Vault
import io.github.engmohamedhosny.routerpage.signin.tempDir
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedRouterEditsTest {

    private val dir = tempDir()
    private val routers = RouterRepository(File(dir, "routers.json"), Vault(File(dir, "vault.json"), FakeKeys()))
    private val ended = ArrayList<String>()
    private val disarmed = ArrayList<String>()
    private val edits = SavedRouterEdits(routers, { disarmed += it }) { ended += it }

    private fun add(password: String? = "pw-123"): String =
        (routers.add("Home", "192.168.1.1", "admin", password?.toCharArray()) as SaveResult.Saved).router.id

    private fun save(
        id: String?,
        name: String = "Home",
        address: String = "192.168.1.1",
        user: String = "admin",
        remember: Boolean = true,
        password: CharArray = CharArray(0),
    ) = edits.save(id, name, address, user, remember, password)

    private fun CharArray.zeroed() = all { it == '\u0000' }

    @Test
    fun `the typed password is zeroed on every outcome`() {
        for (name in listOf("Home", "")) {
            val password = "secret".toCharArray()
            save(null, name = name, password = password)
            assertTrue(name, password.zeroed())
        }
        val forgotten = "secret".toCharArray()
        save(null, remember = false, password = forgotten)
        assertTrue(forgotten.zeroed())
    }

    @Test
    fun `remember without any password changes nothing`() {
        assertEquals(SavedRouterEdits.Outcome.PasswordMissing, save(null))
        assertTrue(routers.list().isEmpty())

        val id = add(password = null)
        assertEquals(SavedRouterEdits.Outcome.PasswordMissing, save(id, address = "192.168.1.9"))
        assertEquals("192.168.1.1", routers.get(id)!!.address)
        assertTrue(ended.isEmpty())
    }

    @Test
    fun `only an edit of what may be sent ends the router's opens`() {
        val id = add()
        save(id, name = "Renamed")
        assertTrue(ended.isEmpty())
        assertTrue(disarmed.isEmpty())
        assertTrue(routers.get(id)!!.hasPassword)

        save(id, user = "root")
        save(id, user = "root", address = "192.168.1.2")
        save(id, user = "root", address = "192.168.1.2", password = "new".toCharArray())
        save(id, user = "root", address = "192.168.1.2", remember = false)
        assertEquals(listOf(id, id, id, id), ended)
        assertFalse(routers.get(id)!!.hasPassword)
    }

    @Test
    fun `forget and remove end the opens first`() {
        val id = add()
        edits.forgetSignIn(id)
        assertFalse(routers.get(id)!!.hasPassword)
        edits.remove(id)
        assertTrue(routers.list().isEmpty())
        assertEquals(listOf(id, id), ended)
        // the HTTP auth of its address goes too, open or not
        assertEquals(listOf("192.168.1.1", "192.168.1.1"), disarmed)
    }
}
