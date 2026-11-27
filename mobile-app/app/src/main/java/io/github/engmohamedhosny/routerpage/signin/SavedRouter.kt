package io.github.engmohamedhosny.routerpage.signin

import java.io.File
import java.security.SecureRandom

/** A saved router. The password is never here: [passwordRef] names its [Vault] entry. */
data class SavedRouter(
    val id: String,
    val name: String,
    /** as typed: `192.168.1.1` or `router.home:8080` */
    val address: String,
    val user: String = "",
    /** null = no saved sign-in */
    val passwordRef: String? = null,
    /** what the first verified sign-in learned about the router */
    val binding: TrustBinding? = null,
    /** the user's opt-in to silent sign-in on one access point (plain http) */
    val bssid: BssidBinding? = null,
    /** hash of the login page a verified sign-in used */
    val pageFingerprint: String? = null,
    /** the next open asks before sending anything */
    val lastSignInFailed: Boolean = false,
) {
    val hasPassword: Boolean get() = passwordRef != null

    /** The password travels over plain http. */
    val unencrypted: Boolean get() = hasPassword && binding?.scheme == "http"

    val parsedAddress: RouterAddress? get() = RouterAddress.parse(address)
}

sealed interface SaveResult {
    data class Saved(val router: SavedRouter) : SaveResult

    data object BadName : SaveResult

    data object BadAddress : SaveResult

    data object NoSuchRouter : SaveResult

    /** the Keystore or the disk refused; nothing was changed */
    data object NotStored : SaveResult
}

/** Saved routers in one JSON file in app-private storage. The edit rules are the desktop store's. */
class RouterRepository(private val file: File, private val vault: Vault) {

    private var records: List<SavedRouter> = load()

    @Synchronized
    fun list(): List<SavedRouter> = records

    @Synchronized
    fun get(id: String): SavedRouter? = records.firstOrNull { it.id == id }

    /** @param password null or empty saves no sign-in. The caller zeroes it. */
    @Synchronized
    fun add(name: String, address: String, user: String = "", password: CharArray? = null): SaveResult {
        if (name.isBlank()) return SaveResult.BadName
        if (RouterAddress.parse(address) == null) return SaveResult.BadAddress
        val id = "r" + ByteArray(9).also(SecureRandom()::nextBytes).toHex()
        var router = SavedRouter(id, name.trim(), address.trim())
        if (password != null && password.isNotEmpty()) {
            if (!vault.put(id, password)) return SaveResult.NotStored
            router = router.copy(user = user, passwordRef = id)
        }
        if (!store(records + router)) {
            vault.remove(id)
            return SaveResult.NotStored
        }
        return SaveResult.Saved(router)
    }

    /**
     * An omitted (or empty) password keeps the stored one. A new password or another account starts
     * trust over; a new address keeps the binding, so sign-in asks before using it there.
     */
    @Synchronized
    fun update(id: String, name: String, address: String, user: String, password: CharArray? = null): SaveResult {
        val old = get(id) ?: return SaveResult.NoSuchRouter
        if (name.isBlank()) return SaveResult.BadName
        if (RouterAddress.parse(address) == null) return SaveResult.BadAddress
        val fresh = password != null && password.isNotEmpty()
        var next = old.copy(name = name.trim(), address = address.trim())
        if (fresh) {
            if (!vault.put(id, password)) return SaveResult.NotStored
            next = next.copy(user = user, passwordRef = id).untrusted()
        } else if (old.hasPassword) {
            next = next.copy(user = user)
            if (user != old.user) next = next.untrusted()
        }
        return if (store(records.map { if (it.id == id) next else it })) SaveResult.Saved(next) else SaveResult.NotStored
    }

    @Synchronized
    fun remove(id: String): Boolean {
        if (get(id) == null) return false
        vault.remove(id)
        return commit(records.filter { it.id != id })
    }

    /** A user's edit: undone when it cannot be written. */
    private fun store(next: List<SavedRouter>): Boolean {
        val old = records
        if (commit(next)) return true
        records = old
        return false
    }

    /** Removes the saved sign-in and everything learned from it. */
    @Synchronized
    fun forgetSignIn(id: String): Boolean {
        val old = get(id) ?: return false
        vault.remove(id)
        return replace(SavedRouter(old.id, old.name, old.address))
    }

    /**
     * Turns the access point binding on ([bssid] is the current one, read by the UI) or off (null).
     * Returns false when [bssid] is unreadable.
     */
    @Synchronized
    fun setBssid(id: String, bssid: String?): Boolean {
        val old = get(id) ?: return false
        if (bssid == null) return replace(old.copy(bssid = null))
        val binding = BssidBinding.create(bssid) ?: return false
        return replace(old.copy(bssid = binding))
    }

    /** The vault could not open the entry: there is no saved sign-in until the user types it again. */
    @Synchronized
    internal fun passwordLost(id: String) {
        val old = get(id) ?: return
        replace(old.copy(passwordRef = null))
    }

    /** Applies [change] to the router if it still has a saved sign-in. */
    @Synchronized
    internal fun learn(id: String, change: (SavedRouter) -> SavedRouter) {
        val old = get(id)?.takeIf { it.hasPassword } ?: return
        replace(change(old))
    }

    private fun SavedRouter.untrusted() = copy(binding = null, pageFingerprint = null, lastSignInFailed = false)

    private fun replace(router: SavedRouter): Boolean = commit(records.map { if (it.id == router.id) router else it })

    private fun commit(next: List<SavedRouter>): Boolean {
        // kept in memory even if the write fails: a failed sign-in must still be remembered this run
        records = next
        return PrivateFile.write(file, Json.write(mapOf("version" to 1L, "routers" to next.map(::encode))))
    }

    private fun load(): List<SavedRouter> {
        val text = PrivateFile.read(file) ?: return emptyList()
        val root = Json.parseOrNull(text) as? Map<*, *>
        val routers = root?.get("routers") as? List<*>
        if (routers == null) {
            // unreadable: keep a copy rather than overwrite it with an empty list
            file.renameTo(File(file.path + ".bad"))
            return emptyList()
        }
        return routers.mapNotNull(::decode)
    }

    private fun encode(r: SavedRouter): Map<String, Any?> = mapOf(
        "id" to r.id,
        "name" to r.name,
        "address" to r.address,
        "user" to r.user,
        "passwordRef" to r.passwordRef,
        "binding" to r.binding?.let {
            mapOf("host" to it.host, "scheme" to it.scheme, "port" to it.port, "certSha256" to it.certSha256)
        },
        "bssid" to r.bssid?.let { mapOf("salt" to it.salt, "hash" to it.hash) },
        "pageFingerprint" to r.pageFingerprint,
        "lastSignInFailed" to r.lastSignInFailed,
    )

    private fun decode(raw: Any?): SavedRouter? {
        val map = raw as? Map<*, *> ?: return null
        val binding = (map["binding"] as? Map<*, *>)?.let {
            val host = it["host"] as? String
            val scheme = it["scheme"] as? String
            val port = (it["port"] as? Number)?.toInt()
            // a damaged binding must not read as "first use": keep one that matches nothing
            if (host == null || scheme == null || port == null) {
                TrustBinding("", "", 0)
            } else {
                TrustBinding(host, scheme, port, it["certSha256"] as? String)
            }
        }
        val bssid = (map["bssid"] as? Map<*, *>)?.let {
            BssidBinding(it["salt"] as? String ?: return@let null, it["hash"] as? String ?: return@let null)
        }
        return SavedRouter(
            id = map["id"] as? String ?: return null,
            name = map["name"] as? String ?: return null,
            address = map["address"] as? String ?: return null,
            user = map["user"] as? String ?: "",
            passwordRef = map["passwordRef"] as? String,
            binding = binding,
            bssid = bssid,
            pageFingerprint = map["pageFingerprint"] as? String,
            lastSignInFailed = map["lastSignInFailed"] == true,
        )
    }
}
