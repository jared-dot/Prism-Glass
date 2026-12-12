package com.prism.music.connect

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.Base64

/** Android Keystore wraps existing paired keys. Never fall back to plaintext if the key cannot be used. */
internal class AndroidPairingVault(private val prefs: SharedPreferences) {
    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    @Synchronized fun read(id: String): String? = runCatching {
        val saved = prefs.getString("k:$id", null) ?: return null
        if (!saved.startsWith(PREFIX)) {
            if (LinkKeys.unhex(saved)?.size != 32) return null
            write(id, prefs.getString("n:$id", "Prism device") ?: "Prism device", saved)
            return saved
        }
        val all = Base64.getDecoder().decode(saved.removePrefix(PREFIX)); require(all.size == 60)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(false) ?: return null, GCMParameterSpec(128, all, 0, 12)); c.updateAAD(id.toByteArray(Charsets.UTF_8))
        LinkKeys.hex(c.doFinal(all, 12, all.size - 12))
    }.getOrNull()
    @Synchronized fun write(id: String, name: String, secret: String) {
        require(id.length in 1..100 && LinkKeys.unhex(secret)?.size == 32)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, requireNotNull(key(true)))
        c.updateAAD(id.toByteArray(Charsets.UTF_8))
        val plain = requireNotNull(LinkKeys.unhex(secret))
        val sealed = try { c.iv + c.doFinal(plain) } finally { plain.fill(0) }
        check(prefs.edit().putString("k:$id", PREFIX + Base64.getEncoder().encodeToString(sealed)).putString("n:$id", name.take(60)).commit())
    }
    @Synchronized fun forget(id: String) { check(prefs.edit().remove("k:$id").remove("n:$id").commit()) }
    companion object { private const val ALIAS = "prism_connect_pairing_v1"; private const val PREFIX = "gcm1:" }
}
