package com.kpyruy.takt.core.data.uis

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class UisBackgroundState { OFF, ACTIVE, SIGN_IN_REQUIRED }

/** The separate device key can resume an opted-in session without unlocking the password. */
internal class UisBackgroundSession(private val preferences: SharedPreferences) {
    private val current = MutableStateFlow(when (preferences.getString(SESSION, null)) {
        null -> UisBackgroundState.OFF
        "" -> UisBackgroundState.SIGN_IN_REQUIRED
        else -> UisBackgroundState.ACTIVE
    })
    val state = current.asStateFlow()
    private var lastCookie: String? = null

    @Synchronized
    fun save(cookie: String, enable: Boolean = false) {
        if (!enable && current.value == UisBackgroundState.OFF) return
        if (cookie == lastCookie) return
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(owner())
        val plain = cookie.toByteArray()
        val sealed = try { cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
        check(preferences.edit().putString(SESSION, Base64.encodeToString(sealed, Base64.NO_WRAP))
            .remove(NOTIFIED).commit())
        lastCookie = cookie
        current.value = UisBackgroundState.ACTIVE
    }

    @Synchronized
    fun read(): String? {
        if (current.value != UisBackgroundState.ACTIVE) return null
        return try {
            val sealed = Base64.decode(requireNotNull(preferences.getString(SESSION, null)), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_SIZE))
            cipher.updateAAD(owner())
            val plain = cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE)
            try { plain.decodeToString() } finally { plain.fill(0) }
        } catch (_: Exception) {
            expire()
            null
        }
    }

    @Synchronized
    fun expire() {
        if (current.value != UisBackgroundState.ACTIVE) return
        lastCookie = null
        preferences.edit().putString(SESSION, "").apply()
        current.value = UisBackgroundState.SIGN_IN_REQUIRED
    }

    @Synchronized
    fun disable() {
        lastCookie = null
        preferences.edit().remove(SESSION).remove(NOTIFIED).apply()
        current.value = UisBackgroundState.OFF
    }

    @Synchronized
    fun notifyOnce(notify: () -> Boolean): Boolean {
        if (current.value == UisBackgroundState.OFF) return notify()
        if (preferences.getBoolean(NOTIFIED, false)) return true
        if (!notify()) return false
        preferences.edit().putBoolean(NOTIFIED, true).apply()
        return true
    }

    private fun owner() = requireNotNull(preferences.getString("student_owner_key", null)).toByteArray()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    private companion object {
        const val SESSION = "uis_background_session"
        const val NOTIFIED = "uis_background_sign_in_notified"
        const val KEY_ALIAS = "takt_uis_background_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
