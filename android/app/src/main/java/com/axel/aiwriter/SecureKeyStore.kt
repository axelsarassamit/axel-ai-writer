package com.axel.aiwriter

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object SecureKeyStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "axel_gemini_api_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val SECRETS_FILE = "axel_ai_writer_secrets"
    private const val LEGACY_FILE = "axel_ai_writer"
    private const val KEY_ENC = "api_key_enc"
    private const val KEY_IV = "api_key_iv"
    private const val KEY_LEGACY_API = "api_key"

    fun readApiKey(context: Context): String {
        val secrets = context.getSharedPreferences(SECRETS_FILE, Context.MODE_PRIVATE)
        val encB64 = secrets.getString(KEY_ENC, null)
        val ivB64 = secrets.getString(KEY_IV, null)
        if (!encB64.isNullOrBlank() && !ivB64.isNullOrBlank()) {
            val decrypted = decryptSlot(encB64, ivB64)
            if (decrypted != null) {
                clearLegacyKey(context)
                return decrypted
            }
            secrets.edit().remove(KEY_ENC).remove(KEY_IV).apply()
        }

        val legacyPrefs = context.getSharedPreferences(LEGACY_FILE, Context.MODE_PRIVATE)
        val legacyKey = legacyPrefs.getString(KEY_LEGACY_API, "")?.trim().orEmpty()
        if (legacyKey.isNotBlank()) {
            writeApiKey(context, legacyKey)
        }
        return legacyKey
    }

    fun writeApiKey(context: Context, rawKey: String) {
        val clean = rawKey.trim()
        val secrets = context.getSharedPreferences(SECRETS_FILE, Context.MODE_PRIVATE)
        if (clean.isBlank()) {
            secrets.edit().remove(KEY_ENC).remove(KEY_IV).apply()
            clearLegacyKey(context)
            return
        }

        val encrypted = encryptWithRetry(clean) ?: return
        secrets.edit()
            .putString(KEY_ENC, Base64.getEncoder().encodeToString(encrypted.first))
            .putString(KEY_IV, Base64.getEncoder().encodeToString(encrypted.second))
            .apply()
        clearLegacyKey(context)
    }

    fun readSecret(context: Context, slot: String): String {
        val secrets = context.getSharedPreferences(SECRETS_FILE, Context.MODE_PRIVATE)
        val encKey = "${slot}_enc"
        val ivKey = "${slot}_iv"
        val encB64 = secrets.getString(encKey, null) ?: return ""
        val ivB64 = secrets.getString(ivKey, null) ?: return ""
        if (encB64.isBlank() || ivB64.isBlank()) return ""
        val decrypted = decryptSlot(encB64, ivB64)
        if (decrypted == null) {
            secrets.edit().remove(encKey).remove(ivKey).apply()
            return ""
        }
        return decrypted
    }

    fun writeSecret(context: Context, slot: String, plainText: String): Boolean {
        val clean = plainText.trim()
        if (clean.isBlank()) {
            clearSecret(context, slot)
            return true
        }
        val encrypted = encryptWithRetry(clean) ?: return false
        val secrets = context.getSharedPreferences(SECRETS_FILE, Context.MODE_PRIVATE)
        secrets.edit()
            .putString("${slot}_enc", Base64.getEncoder().encodeToString(encrypted.first))
            .putString("${slot}_iv", Base64.getEncoder().encodeToString(encrypted.second))
            .apply()
        return true
    }

    fun clearSecret(context: Context, slot: String) {
        val secrets = context.getSharedPreferences(SECRETS_FILE, Context.MODE_PRIVATE)
        secrets.edit()
            .remove("${slot}_enc")
            .remove("${slot}_iv")
            .apply()
    }

    private fun decryptSlot(encB64: String, ivB64: String): String? = runCatching {
        val cipherBytes = Base64.getDecoder().decode(encB64)
        val iv = Base64.getDecoder().decode(ivB64)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8).trim()
    }.getOrNull()

    private fun clearLegacyKey(context: Context) {
        val legacyPrefs = context.getSharedPreferences(LEGACY_FILE, Context.MODE_PRIVATE)
        if (legacyPrefs.contains(KEY_LEGACY_API)) {
            legacyPrefs.edit().remove(KEY_LEGACY_API).apply()
        }
    }

    private fun encryptWithRetry(plainText: String): Pair<ByteArray, ByteArray>? {
        return runCatching { encrypt(plainText, getOrCreateKey()) }.recoverCatching {
            resetKey()
            encrypt(plainText, getOrCreateKey())
        }.getOrNull()
    }

    private fun encrypt(plainText: String, key: SecretKey): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return ciphertext to cipher.iv
    }

    private fun resetKey() {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = runCatching { ks.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
