package com.tracker.mvp.data.local.prefs

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

data class StoredSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val userEmail: String,
    val userName: String
)

fun interface SecretKeyProvider {
    fun getOrCreateKey(): SecretKey
}

private object AndroidKeyStoreKeyProvider : SecretKeyProvider {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "sms_expense_token_aes_key"

    override fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        return (keyStore.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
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
            generator.generateKey()
        }
    }
}

@Singleton
class TokenStorage internal constructor(
    context: Context,
    private val keyProvider: SecretKeyProvider
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context, AndroidKeyStoreKeyProvider)

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _sessionFlow = MutableStateFlow(readSessionSync())
    val sessionFlow: StateFlow<StoredSession?> = _sessionFlow.asStateFlow()

    private val _authExpiredEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val authExpiredEvents: SharedFlow<Unit> = _authExpiredEvents.asSharedFlow()

    @Synchronized
    fun saveSession(session: StoredSession) {
        val encryptedAccess = encrypt(session.accessToken)
        val encryptedRefresh = encrypt(session.refreshToken)
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, encryptedAccess)
            .putString(KEY_REFRESH_TOKEN, encryptedRefresh)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_USER_EMAIL, session.userEmail)
            .putString(KEY_USER_NAME, session.userName)
            .commit()
        _sessionFlow.value = session
    }

    @Synchronized
    fun updateTokens(accessToken: String, refreshToken: String) {
        val current = readSessionSync()
        if (current == null) {
            clear(emitExpired = true)
            throw IllegalStateException("Stored session unavailable or decryption failed")
        }
        try {
            saveSession(current.copy(accessToken = accessToken, refreshToken = refreshToken))
        } catch (e: Throwable) {
            clear(emitExpired = true)
            throw e
        }
    }

    @Synchronized
    fun getAccessToken(): String? = _sessionFlow.value?.accessToken

    @Synchronized
    fun getRefreshToken(): String? = _sessionFlow.value?.refreshToken

    @Synchronized
    fun getSession(): StoredSession? = _sessionFlow.value

    @Synchronized
    fun clear(emitExpired: Boolean = false) {
        prefs.edit().clear().commit()
        _sessionFlow.value = null
        if (emitExpired) {
            _authExpiredEvents.tryEmit(Unit)
        }
    }

    private fun readSessionSync(): StoredSession? {
        val rawAccess = prefs.getString(KEY_ACCESS_TOKEN, null) ?: return null
        val rawRefresh = prefs.getString(KEY_REFRESH_TOKEN, null) ?: return null
        val accessResult = decryptResult(rawAccess)
        val refreshResult = decryptResult(rawRefresh)
        if (accessResult is DecryptResult.PermanentFailure || refreshResult is DecryptResult.PermanentFailure) {
            prefs.edit().clear().commit()
            return null
        }
        val access = (accessResult as? DecryptResult.Ok)?.value ?: return null
        val refresh = (refreshResult as? DecryptResult.Ok)?.value ?: return null
        val userId = prefs.getString(KEY_USER_ID, null) ?: return null
        val email = prefs.getString(KEY_USER_EMAIL, null) ?: return null
        val name = prefs.getString(KEY_USER_NAME, null) ?: return null
        return StoredSession(access, refresh, userId, email, name)
    }

    private fun encrypt(plainText: String): String {
        return try {
            val key = keyProvider.getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(1 + iv.size + encrypted.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
            ENC_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (e: Throwable) {
            throw IllegalStateException("Secure token encryption failed; refusing to store plaintext tokens", e)
        }
    }

    private sealed interface DecryptResult {
        data class Ok(val value: String) : DecryptResult
        data object PermanentFailure : DecryptResult
        data object TransientFailure : DecryptResult
    }

    private fun decryptResult(stored: String): DecryptResult {
        if (!stored.startsWith(ENC_PREFIX)) return DecryptResult.PermanentFailure
        return try {
            val key = keyProvider.getOrCreateKey()
            val raw = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            if (raw.isEmpty()) return DecryptResult.PermanentFailure
            val ivLen = raw[0].toInt() and 0xFF
            if (ivLen <= 0 || raw.size <= 1 + ivLen) return DecryptResult.PermanentFailure
            val iv = raw.copyOfRange(1, 1 + ivLen)
            val cipherText = raw.copyOfRange(1 + ivLen, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            DecryptResult.Ok(String(cipher.doFinal(cipherText), StandardCharsets.UTF_8))
        } catch (_: javax.crypto.AEADBadTagException) {
            DecryptResult.PermanentFailure
        } catch (_: android.security.keystore.KeyPermanentlyInvalidatedException) {
            DecryptResult.PermanentFailure
        } catch (_: IllegalArgumentException) {
            DecryptResult.PermanentFailure
        } catch (_: Throwable) {
            DecryptResult.TransientFailure
        }
    }

    companion object {
        private const val PREFS_NAME = "secure_token_storage"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val ENC_PREFIX = "enc:v1:"

        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_EMAIL = "user_email"
        private const val KEY_USER_NAME = "user_name"
    }
}
