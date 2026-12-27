package dev.xkaper.tagalong.core.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Encrypts everything that may hold a secret before it reaches the database. */
interface Vault {
    fun seal(plain: ByteArray): ByteArray
    /** Null when the data was changed or the key is gone. */
    fun open(sealed: ByteArray): ByteArray?
}

fun Vault.sealText(text: String) = seal(text.encodeToByteArray())
fun Vault.openText(sealed: ByteArray): String? = open(sealed)?.decodeToString()

/** AES-256 GCM with a random 12 byte nonce in front of the data. */
open class AesVault(private val key: () -> SecretKey) : Vault {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray? = try {
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
        cipher.doFinal(sealed, 12, sealed.size - 12)
    } catch (_: GeneralSecurityException) { null } catch (_: IllegalArgumentException) { null }

    private companion object { const val MODE = "AES/GCM/NoPadding" }
}

/** The key lives in the Android Keystore and never leaves this phone, not even in a backup. */
class KeystoreVault : AesVault(cachedKey()) {
    private companion object {
        const val ALIAS = "tagalong.library"
        fun cachedKey(): () -> SecretKey {
            val key by lazy {
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                (store.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                    init(
                        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
                    )
                    generateKey()
                }
            }
            return { key }
        }
    }
}

/** Protects a backup file that includes secrets with a password the user picks. */
internal object PasswordBox {
    private const val ROUNDS = 310_000
    fun seal(plain: ByteArray, password: String): ByteArray {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        return salt + AesVault { key(password, salt) }.seal(plain)
    }

    fun open(sealed: ByteArray, password: String): ByteArray? {
        if (sealed.size < 45) return null
        val salt = sealed.copyOf(16)
        return AesVault { key(password, salt) }.open(sealed.copyOfRange(16, sealed.size))
    }

    private fun key(password: String, salt: ByteArray): SecretKey =
        SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256)).encoded, "AES")
}
