package fr.perso.debitsdoubsloue.meteo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Clé Météo-France stockée chiffrée (AES-GCM, clé matérielle Android Keystore).
 * La valeur n'est jamais journalisée ni envoyée ailleurs qu'aux serveurs Météo-France.
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secure", Context.MODE_PRIVATE)
    private val alias = "meteofrance_key"
    private val _hasKey = MutableStateFlow(prefs.contains(PREF) || testOverride != null)
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun save(value: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = c.doFinal(value.trim().toByteArray())
        prefs.edit().putString(PREF, Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)).apply()
        _hasKey.value = true
    }

    fun load(): String? = testOverride ?: runCatching {
        val s = prefs.getString(PREF, null) ?: return null
        val (iv, ct) = s.split(":").let { Base64.decode(it[0], Base64.NO_WRAP) to Base64.decode(it[1], Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        String(c.doFinal(ct))
    }.getOrNull()

    fun clear() { prefs.edit().remove(PREF).apply(); _hasKey.value = false }

    companion object {
        private const val PREF = "mf"
        /** Uniquement pour les tests de captures (Robolectric n'a pas d'Android Keystore). */
        @Volatile var testOverride: String? = null
    }
}
