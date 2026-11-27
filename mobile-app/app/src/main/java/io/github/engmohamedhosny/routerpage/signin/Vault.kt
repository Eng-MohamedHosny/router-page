package io.github.engmohamedhosny.routerpage.signin

import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where the vault's AES-256 key lives: the Android Keystore, or a fake in tests. */
interface KeyProvider {
    /** The key, created on first use. May throw for any Keystore trouble. */
    fun key(): SecretKey

    /** Forgets the key, so the next [key] makes a new one. */
    fun reset()
}

sealed interface VaultResult {
    /** The caller zeroes [chars] as soon as it has used them. */
    class Password(val chars: CharArray) : VaultResult

    /** The password is gone or cannot be opened: the user has to type it again. */
    data object ReenterPassword : VaultResult
}

/**
 * Saved router passwords (plan §7): AES-256-GCM, a fresh 12-byte IV per entry, the router id as
 * associated data, so an entry cannot be moved to another router. Nothing here logs.
 */
class Vault(private val file: File, private val keys: KeyProvider) {

    private class Entry(val iv: ByteArray, val data: ByteArray)

    /** Returns false when the password could not be encrypted or written. Does not zero [password]. */
    @Synchronized
    fun put(routerId: String, password: CharArray): Boolean {
        val plain = utf8(password)
        try {
            val entries = read()
            entries[routerId] = try {
                encrypt(routerId, plain)
            } catch (e: Exception) {
                // a broken key (e.g. a StrongBox that fails at use): start over with a new one, but
                // only when no other router's password depends on it
                if (entries.keys.any { it != routerId }) throw e
                keys.reset()
                encrypt(routerId, plain)
            }
            return write(entries)
        } catch (_: Exception) {
            return false
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun get(routerId: String): VaultResult {
        val entry = read()[routerId] ?: return VaultResult.ReenterPassword
        var plain: ByteArray? = null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keys.key(), GCMParameterSpec(TAG_BITS, entry.iv))
            cipher.updateAAD(routerId.toByteArray(Charsets.UTF_8))
            plain = cipher.doFinal(entry.data)
            VaultResult.Password(chars(plain))
        } catch (_: Exception) {
            // any Keystore or decryption error: the entry is worthless, drop it
            remove(routerId)
            VaultResult.ReenterPassword
        } finally {
            plain?.fill(0)
        }
    }

    @Synchronized
    fun contains(routerId: String): Boolean = routerId in read()

    @Synchronized
    fun remove(routerId: String) {
        val entries = read()
        if (entries.remove(routerId) != null) write(entries)
    }

    private fun encrypt(routerId: String, plain: ByteArray): Entry {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // no caller-supplied IV: the Keystore (and the JVM provider) draw a random 12-byte one
        cipher.init(Cipher.ENCRYPT_MODE, keys.key())
        cipher.updateAAD(routerId.toByteArray(Charsets.UTF_8))
        val data = cipher.doFinal(plain)
        val iv = cipher.iv
        check(iv != null && iv.size == IV_BYTES) { "unexpected IV" }
        return Entry(iv, data)
    }

    private fun read(): MutableMap<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        val root = Json.parseOrNull(PrivateFile.read(file)) as? Map<*, *> ?: return out
        val entries = root["entries"] as? Map<*, *> ?: return out
        for ((id, raw) in entries) {
            val map = raw as? Map<*, *> ?: continue
            try {
                out[id as String] = Entry((map["iv"] as String).hexToBytes(), (map["data"] as String).hexToBytes())
            } catch (_: Exception) {
                // a damaged entry reads as missing
            }
        }
        return out
    }

    private fun write(entries: Map<String, Entry>): Boolean = PrivateFile.write(
        file,
        Json.write(
            mapOf(
                "version" to 1L,
                "entries" to entries.mapValues { mapOf("iv" to it.value.iv.toHex(), "data" to it.value.data.toHex()) },
            ),
        ),
    )

    private fun utf8(chars: CharArray): ByteArray {
        val buffer = Charsets.UTF_8.encode(CharBuffer.wrap(chars))
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        if (buffer.hasArray()) buffer.array().fill(0)
        return bytes
    }

    private fun chars(bytes: ByteArray): CharArray {
        val buffer = Charsets.UTF_8.decode(ByteBuffer.wrap(bytes))
        val chars = CharArray(buffer.remaining())
        buffer.get(chars)
        if (buffer.hasArray()) buffer.array().fill('\u0000')
        return chars
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val IV_BYTES = 12
    }
}

/** A small file in app-private storage, replaced whole. */
internal object PrivateFile {
    fun read(file: File): String? = try {
        if (file.isFile) file.readText(Charsets.UTF_8) else null
    } catch (_: Exception) {
        null
    }

    fun write(file: File, text: String): Boolean = try {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.outputStream().use {
            it.write(text.toByteArray(Charsets.UTF_8))
            it.fd.sync()
        }
        // rename replaces atomically on Android; the delete is for filesystems where it does not
        temp.renameTo(file) || (file.delete() && temp.renameTo(file))
    } catch (_: Exception) {
        false
    }
}
