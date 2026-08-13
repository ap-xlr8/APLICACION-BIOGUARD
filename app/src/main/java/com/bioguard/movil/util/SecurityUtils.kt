package com.bioguard.movil.util

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object SecurityUtils {

    private const val KEY_ALIAS = "BioGuardMasterKey"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val PREFS_FILE = "bioguard_secure_prefs"
    private const val DB_PASSPHRASE_KEY = "bioguard_db_passphrase"

    fun getMasterKey(context: Context): MasterKey {
        return MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    fun getEncryptedSharedPreferences(context: Context) = EncryptedSharedPreferences.create(
        context,
        PREFS_FILE,
        getMasterKey(context),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun getOrCreateDatabasePassphrase(context: Context): ByteArray {
        val prefs = getEncryptedSharedPreferences(context)
        var existingPassphraseHex = prefs.getString(DB_PASSPHRASE_KEY, null)

        if (existingPassphraseHex == null) {
            val randomBytes = ByteArray(32)
            SecureRandom().nextBytes(randomBytes)
            existingPassphraseHex = randomBytes.toHexString()
            check(prefs.edit().putString(DB_PASSPHRASE_KEY, existingPassphraseHex).commit()) {
                "Could not persist database encryption key"
            }
        }

        return existingPassphraseHex.hexToByteArray()
    }

    private fun ByteArray.toHexString(): String {
        return joinToString("") { "%02x".format(it) }
    }

    private fun String.hexToByteArray(): ByteArray {
        check(length % 2 == 0) { "Must have an even length" }
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private const val PII_KEY_ALIAS = "BioGuardPiiKey"
    private const val GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE_BYTES = 12
    private const val TAG_LENGTH_BITS = 128

    private fun getOrCreatePiiKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(PII_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                PII_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGenerator.generateKey()
    }

    fun encryptPii(plainText: String?): String? {
        if (plainText.isNullOrBlank()) return plainText
        return try {
            val cipher = Cipher.getInstance(GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreatePiiKey())
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            "ENC:" + android.util.Base64.encodeToString(iv + cipherText, android.util.Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    fun decryptPii(cipherData: String?): String? {
        if (cipherData.isNullOrBlank()) return null
        if (!cipherData.startsWith("ENC:")) return cipherData
        return try {
            val rawBase64 = cipherData.removePrefix("ENC:")
            val data = android.util.Base64.decode(rawBase64, android.util.Base64.NO_WRAP)
            if (data.size <= IV_SIZE_BYTES) return null
            val iv = data.copyOfRange(0, IV_SIZE_BYTES)
            val cipherText = data.copyOfRange(IV_SIZE_BYTES, data.size)
            val cipher = Cipher.getInstance(GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreatePiiKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
