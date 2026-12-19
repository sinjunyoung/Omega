package com.sinjunyoung.omega.net

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Passwords kept by the app (network folders, the ScreenScraper account), encrypted with an AES-GCM key kept in the Android Keystore: the key
 * never leaves the device, so a copy of the app's files (a backup, another phone) holds nothing that
 * opens them. A password that cannot be decrypted any more (the key is gone) reads as empty, and the
 * share asks for it again.
 */
internal object SecretBox {
    private const val TAG = "OmegaSecret"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "omega_network_secrets"
    private const val PREFIX = "v1:"
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128

    /** The encrypted form of [plain]; "" when the Keystore fails, so the password is asked again and never kept in plain text. */
    fun seal(plain: String): String {
        if (plain.isEmpty()) {
            return ""
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            PREFIX + Base64.encodeToString(sealed, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.w(TAG, "cannot encrypt a password: ${e.javaClass.simpleName}: ${e.message}")
            ""
        }
    }

    fun open(sealed: String): String {
        if (!sealed.startsWith(PREFIX)) {
            return ""
        }
        return try {
            val bytes = Base64.decode(sealed.substring(PREFIX.length), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_SIZE))
            String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "a saved password cannot be read any more: ${e.javaClass.simpleName}")
            ""
        }
    }

    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
