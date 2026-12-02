package com.dn0ne.player.core.data

import android.content.Context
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
 * Stores the Discord sign-in encrypted with a hardware-backed Android Keystore
 * key, so it can't be read from the app's data or a backup. The file is also
 * excluded from backups (see backup_rules.xml / data_extraction_rules.xml).
 */
internal class DiscordTokenStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also {
        // Earlier test builds stored a raw account token under this key
        it.edit().remove("token").apply()
    }

    fun read(): String? {
        val stored = prefs.getString(TOKEN_KEY, null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, IV_SIZE)
            val encrypted = bytes.copyOfRange(IV_SIZE, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            }
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't decrypt Discord token", e)
            null
        }
    }

    fun write(token: String?) {
        if (token == null) {
            prefs.edit().remove(TOKEN_KEY).apply()
            return
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            }
            val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            val payload = cipher.iv + encrypted
            prefs.edit()
                .putString(TOKEN_KEY, Base64.encodeToString(payload, Base64.NO_WRAP))
                .apply()
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't encrypt Discord token", e)
        }
    }

    fun readPending(): String? = prefs.getString(PENDING_KEY, null)

    fun writePending(value: String?) {
        prefs.edit().apply {
            if (value == null) remove(PENDING_KEY) else putString(PENDING_KEY, value)
        }.commit() // must survive the app being killed while the browser is open
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "DiscordTokenStore"
        const val PREFS_NAME = "discord-auth"
        // v2: OAuth credentials; older test builds stored a raw account token
        const val TOKEN_KEY = "oauth-credentials"
        const val PENDING_KEY = "pending-login"
        const val KEY_ALIAS = "lotus-discord-token"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
