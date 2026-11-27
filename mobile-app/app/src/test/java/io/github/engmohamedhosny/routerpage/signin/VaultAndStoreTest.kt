package io.github.engmohamedhosny.routerpage.signin

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultAndStoreTest {

    private val dir = tempDir()
    private val file = File(dir, "vault.json")
    private val keys = FakeKeys()
    private val vault = Vault(file, keys)

    private fun password(id: String, from: Vault = vault): String? =
        (from.get(id) as? VaultResult.Password)?.let { String(it.chars) }

    @Suppress("UNCHECKED_CAST")
    private fun entries() = (Json.parse(file.readText()) as Map<String, Any?>)["entries"] as Map<String, Map<String, String>>

    private fun write(entries: Map<String, Map<String, String>>) =
        file.writeText(Json.write(mapOf("version" to 1, "entries" to entries)))

    @Test
    fun aPasswordComesBackAndNeverSitsInTheFileInClear() {
        val secret = "p@ss كلمة 🔑"
        val chars = secret.toCharArray()
        assertTrue(vault.put("r1", chars))

        assertEquals(secret, String(chars))
        assertEquals(secret, password("r1", Vault(file, keys)))
        assertFalse(file.readText().contains("p@ss"))
        assertEquals(24, entries().getValue("r1").getValue("iv").length)
    }

    @Test
    fun everyWriteDrawsANewIv() {
        vault.put("r1", "same".toCharArray())
        val first = entries().getValue("r1")
        vault.put("r1", "same".toCharArray())
        val second = entries().getValue("r1")

        assertNotEquals(first["iv"], second["iv"])
        assertNotEquals(first["data"], second["data"])
    }

    @Test
    fun aCorruptedEntryIsDroppedAndAsksForThePasswordAgain() {
        vault.put("r1", "secret".toCharArray())
        vault.put("r2", "other".toCharArray())
        val entry = entries().getValue("r1")
        val data = entry.getValue("data")
        write(entries() + ("r1" to (entry + ("data" to (if (data[0] == '0') "1" else "0") + data.drop(1)))))

        assertEquals(VaultResult.ReenterPassword, vault.get("r1"))
        assertFalse(vault.contains("r1"))
        assertEquals("other", password("r2"))
    }

    @Test
    fun anEntryMovedToAnotherRouterDoesNotOpen() {
        vault.put("r1", "secret".toCharArray())
        write(mapOf("r2" to entries().getValue("r1")))

        assertEquals(VaultResult.ReenterPassword, vault.get("r2"))
    }

    @Test
    fun keystoreTroubleAndAMissingEntryAskForThePasswordAgain() {
        vault.put("r1", "secret".toCharArray())
        keys.broken = true
        assertEquals(VaultResult.ReenterPassword, vault.get("r1"))
        assertFalse(vault.contains("r1"))
        assertEquals(VaultResult.ReenterPassword, vault.get("nobody"))
    }

    @Test
    fun aKeyThatCannotEncryptIsReplaced() {
        keys.broken = true
        assertTrue(vault.put("r1", "secret".toCharArray()))
        assertEquals(1, keys.resets)
        assertEquals("secret", password("r1"))
    }

    @Test
    fun theKeyIsNotReplacedUnderAnotherRoutersPassword() {
        vault.put("r1", "first".toCharArray())
        keys.broken = true
        assertFalse(vault.put("r2", "second".toCharArray()))
        assertEquals(0, keys.resets)

        keys.broken = false
        assertEquals("first", password("r1"))
    }

    @Test
    fun aLostKeyAndAGarbledFileAreNotErrors() {
        vault.put("r1", "secret".toCharArray())
        keys.reset()
        assertEquals(VaultResult.ReenterPassword, vault.get("r1"))

        file.writeText("not json")
        assertEquals(VaultResult.ReenterPassword, vault.get("r1"))
        assertTrue(vault.put("r1", "again".toCharArray()))
        assertEquals("again", password("r1"))
    }

    // ---------------------------------------------------------------- saved routers

    private val store = File(dir, "routers.json")

    private fun repository() = RouterRepository(store, vault)

    private fun add(repo: RouterRepository, password: String? = "secret") =
        (repo.add("Home", "192.168.1.1", "admin", password?.toCharArray()) as SaveResult.Saved).router

    @Test
    fun routersSurviveAReloadWithoutTheirPasswords() {
        val repo = repository()
        val saved = add(repo)
        repo.learn(saved.id) {
            it.copy(
                binding = TrustBinding("192.168.1.1", "http", 80),
                bssid = BssidBinding.create("AA:BB:CC:DD:EE:FF"),
                pageFingerprint = "abc",
                lastSignInFailed = true,
            )
        }
        val reloaded = repository().get(saved.id)

        assertEquals(repo.get(saved.id), reloaded)
        assertTrue(reloaded!!.unencrypted)
        assertTrue(reloaded.hasPassword)
        assertFalse(store.readText().contains("secret"))
        assertTrue(reloaded.bssid!!.matches("aa:bb:cc:dd:ee:ff"))
        assertFalse(store.readText().contains("aa:bb:cc", ignoreCase = true))
    }

    @Test
    fun editsKeepOrResetTrustAsOnDesktop() {
        val repo = repository()
        val id = add(repo).id
        val binding = TrustBinding("192.168.1.1", "https", 443, "ab")
        repo.learn(id) { it.copy(binding = binding, lastSignInFailed = true) }

        // a new name and address keep it: sign-in will ask before using it there
        repo.update(id, "Flat", "192.168.1.254", "admin")
        assertEquals(binding, repo.get(id)!!.binding)
        assertTrue(repo.get(id)!!.lastSignInFailed)
        assertEquals("secret", password(id))

        repo.update(id, "Flat", "192.168.1.254", "root")
        assertNull(repo.get(id)!!.binding)
        assertFalse(repo.get(id)!!.lastSignInFailed)

        repo.learn(id) { it.copy(binding = binding) }
        repo.update(id, "Flat", "192.168.1.254", "root", "new".toCharArray())
        assertNull(repo.get(id)!!.binding)
        assertEquals("new", password(id))
    }

    @Test
    fun forgettingAndRemovingDropTheVaultEntry() {
        val repo = repository()
        val first = add(repo).id
        val second = add(repo).id

        assertTrue(repo.forgetSignIn(first))
        assertFalse(vault.contains(first))
        assertFalse(repo.get(first)!!.hasPassword)
        assertTrue(repo.remove(second))
        assertFalse(vault.contains(second))
        assertEquals(1, repository().list().size)
    }

    @Test
    fun nothingIsLearnedWithoutASavedSignIn() {
        val repo = repository()
        val id = add(repo, password = null).id
        repo.learn(id) { it.copy(lastSignInFailed = true) }

        assertFalse(repo.get(id)!!.lastSignInFailed)
        assertEquals("", repo.get(id)!!.user)
    }

    @Test
    fun badInputAndABrokenKeystoreSaveNothing() {
        val repo = repository()
        assertEquals(SaveResult.BadName, repo.add(" ", "192.168.1.1"))
        assertEquals(SaveResult.BadAddress, repo.add("x", "ftp://192.168.1.1"))
        assertEquals(SaveResult.NoSuchRouter, repo.update("nope", "x", "1.2.3.4", ""))
        val broken = Vault(
            file,
            object : KeyProvider {
                override fun key() = throw IllegalStateException("no keystore")
                override fun reset() {}
            },
        )
        assertEquals(SaveResult.NotStored, RouterRepository(store, broken).add("x", "1.2.3.4", "u", "p".toCharArray()))
        assertTrue(repository().list().isEmpty())
    }

    @Test
    fun aGarbledStoreIsKeptAsideAndADamagedBindingNeverReadsAsFirstUse() {
        store.writeText("{")
        assertTrue(repository().list().isEmpty())
        assertTrue(File(store.path + ".bad").isFile)

        store.writeText("""{"routers":[{"id":"r1","name":"n","address":"a","passwordRef":"r1","binding":{"host":"a"}}]}""")
        val binding = repository().get("r1")!!.binding
        assertNotNull(binding)
        assertNotEquals("https", binding!!.scheme)
    }
}
