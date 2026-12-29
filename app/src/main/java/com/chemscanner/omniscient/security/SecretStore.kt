package com.chemscanner.omniscient.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Android Keystore-protected local storage; no plaintext fallback. */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("VORTEX_CE_SEALED", Context.MODE_PRIVATE)
    private val alias = "vortex_ce_storage_v1"
    companion object { private val keyLock = Any() }
    private fun key(): SecretKey = synchronized(keyLock) {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return@synchronized it }
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    fun get(name: String): String? = runCatching { getStrict(name) }.getOrNull()
    // Identity restoration must distinguish absent state from corruption.
    fun getStrict(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        val b = Base64.decode(stored, Base64.NO_WRAP)
        require(b.size >= 28)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0,12)))
        c.updateAAD(name.toByteArray(Charsets.UTF_8))
        return String(c.doFinal(b.copyOfRange(12,b.size)), Charsets.UTF_8)
    }
    fun put(name: String, value: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        c.updateAAD(name.toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString(name, Base64.encodeToString(c.iv + c.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)).commit())
    }
    fun clear() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.deleteEntry(alias)
        prefs.edit().clear().commit()
    }
}
