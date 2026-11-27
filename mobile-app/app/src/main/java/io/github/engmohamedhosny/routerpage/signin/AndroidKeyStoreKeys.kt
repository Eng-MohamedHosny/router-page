package io.github.engmohamedhosny.routerpage.signin

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The vault key in the Android Keystore: TEE by default, StrongBox on API 28+ when it works. No
 * user authentication is required (plan §7).
 */
class AndroidKeyStoreKeys(private val alias: String = "routerpage-signin-v1") : KeyProvider {

    @Synchronized
    override fun key(): SecretKey {
        (store().getKey(alias, null) as? SecretKey)?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generateStrongBox()
            } catch (_: Exception) {
                // no StrongBox (StrongBoxUnavailableException) or a broken one: use the TEE
            }
        }
        return generate(builder())
    }

    @Synchronized
    override fun reset() {
        try {
            store().deleteEntry(alias)
        } catch (_: Exception) {
            // nothing to delete
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun generateStrongBox(): SecretKey = generate(builder().setIsStrongBoxBacked(true))

    private fun builder() = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)

    private fun generate(spec: KeyGenParameterSpec.Builder): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(spec.build())
        return generator.generateKey()
    }

    private fun store(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
    }
}

/** The saved routers and their vault, under `files/signin/` (excluded from backup and transfer). */
class SignInStorage(val vault: Vault, val routers: RouterRepository) {
    companion object {
        fun open(context: Context): SignInStorage {
            val dir = File(context.filesDir, "signin")
            val vault = Vault(File(dir, "vault.json"), AndroidKeyStoreKeys())
            return SignInStorage(vault, RouterRepository(File(dir, "routers.json"), vault))
        }
    }
}
