package com.sammykins.ptv.live

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where the rider's own Open Data key is kept. */
interface LiveKey {
    val current: StateFlow<String?>

    fun save(key: String)
}

/** Keeps the key encrypted. Only this app on this phone can read it, because Android holds the other half. */
class SealedLiveKey(
    context: Context,
) : LiveKey {
    private val saved = context.getSharedPreferences("live", Context.MODE_PRIVATE)
    private val shown = MutableStateFlow(read())

    override val current: StateFlow<String?> = shown.asStateFlow()

    override fun save(key: String) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val sealed = cipher.iv + cipher.doFinal(key.encodeToByteArray())
        saved.edit { putString("key", Base64.encodeToString(sealed, Base64.NO_WRAP)) }
        shown.value = key
    }

    private fun read(): String? {
        val sealed = Base64.decode(saved.getString("key", null) ?: return null, Base64.NO_WRAP)
        return try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
            cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES).decodeToString()
        } catch (_: GeneralSecurityException) {
            // Android forgets its half when the app moves to a new phone, so the rider has to enter the key again.
            null
        }
    }

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        val make = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        make.init(
            KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return make.generateKey()
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "live"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
