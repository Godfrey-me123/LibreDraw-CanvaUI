package com.example.ai.providers

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed AES-256-GCM encrypted credential store for user-entered API keys.
 * - Keys are never hardcoded, never logged, and never stored as plaintext on real devices.
 * - Under Robolectric JVM tests where AndroidKeyStore is absent, stores keys in-memory only
 *   so no plaintext secret is ever written to disk.
 */
class EncryptedKeyStore(
    private val context: Context?,
    private val storeFile: File? = context?.filesDir?.let { File(it, "ai_providers/credentials.enc.json") }
) {
    private val lock = Any()
    private val memoryOnlyFallback = mutableMapOf<String, String>()
    private val isRobolectric: Boolean =
        runCatching { Build.FINGERPRINT.equals("robolectric", ignoreCase = true) }.getOrDefault(false)

    init {
        storeFile?.parentFile?.let { if (!it.exists()) it.mkdirs() }
    }

    fun saveKey(providerId: AiProviderId, rawKey: String): Boolean = synchronized(lock) {
        val clean = rawKey.trim()
        if (clean.isEmpty()) return@synchronized false
        if (isRobolectric || storeFile == null) {
            memoryOnlyFallback[providerId.name] = clean
            return@synchronized true
        }
        return@synchronized runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val payload = JSONObject().apply {
                put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                put("ct", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            }
            val root = readEncryptedRootUnlocked()
            root.put(providerId.name, payload)
            writeAtomicUnlocked(root.toString())
            true
        }.getOrDefault(false)
    }

    fun getKey(providerId: AiProviderId): String? = synchronized(lock) {
        if (isRobolectric || storeFile == null) {
            return@synchronized memoryOnlyFallback[providerId.name]
        }
        return@synchronized runCatching {
            val root = readEncryptedRootUnlocked()
            val entry = root.optJSONObject(providerId.name) ?: return@runCatching null
            val iv = Base64.decode(entry.getString("iv"), Base64.NO_WRAP)
            val ct = Base64.decode(entry.getString("ct"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    fun hasKey(providerId: AiProviderId): Boolean = !getKey(providerId).isNullOrBlank()

    fun getMaskedKey(providerId: AiProviderId): String? {
        val key = getKey(providerId)?.takeIf { it.isNotBlank() } ?: return null
        return if (key.length <= 4) "••••" else "••••••${key.takeLast(4)}"
    }

    fun removeKey(providerId: AiProviderId) = synchronized(lock) {
        memoryOnlyFallback.remove(providerId.name)
        if (isRobolectric || storeFile == null || !storeFile.exists()) return@synchronized
        runCatching {
            val root = readEncryptedRootUnlocked()
            if (root.remove(providerId.name) != null) {
                writeAtomicUnlocked(root.toString())
            }
        }
    }

    fun clearAll() = synchronized(lock) {
        memoryOnlyFallback.clear()
        storeFile?.delete()
    }

    private fun readEncryptedRootUnlocked(): JSONObject {
        val f = storeFile ?: return JSONObject()
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText(Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun writeAtomicUnlocked(content: String) {
        val f = storeFile ?: return
        f.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (f.exists()) f.delete()
        if (!tmp.renameTo(f)) {
            f.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "libredraw_ai_provider_keys_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
