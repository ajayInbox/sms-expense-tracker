package com.tracker.mvp

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.prefs.SecretKeyProvider
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.TokenStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyStoreException
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TokenStorageTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("secure_token_storage", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun failsClosedWhenKeystoreUnavailableInsteadOfStoringPlaintext() {
        val storage = TokenStorage(
            context,
            SecretKeyProvider { throw KeyStoreException("Simulated keystore failure") }
        )

        var failure: Throwable? = null
        try {
            storage.saveSession(
                StoredSession("secret-access-jwt", "secret-refresh-token", "u1", "a@b.com", "Alice")
            )
        } catch (t: Throwable) {
            failure = t
        }

        assertThat(failure).isInstanceOf(IllegalStateException::class.java)
        assertThat(storage.getSession()).isNull()
        assertThat(storage.getAccessToken()).isNull()
        assertThat(storage.getRefreshToken()).isNull()

        val rawPrefs = context.getSharedPreferences("secure_token_storage", Context.MODE_PRIVATE)
        assertThat(rawPrefs.getString("access_token", null)).isNull()
        assertThat(rawPrefs.getString("refresh_token", null)).isNull()
    }

    @Test
    fun encryptsAtRestAndRejectsUnprefixedLegacyPlaintextTokens() {
        val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val keyProvider = SecretKeyProvider { aesKey }
        val storage = TokenStorage(context, keyProvider)

        storage.saveSession(
            StoredSession("secret-access-jwt", "secret-refresh-token", "u1", "a@b.com", "Alice")
        )

        val rawPrefs = context.getSharedPreferences("secure_token_storage", Context.MODE_PRIVATE)
        val rawAccess = rawPrefs.getString("access_token", null)!!
        val rawRefresh = rawPrefs.getString("refresh_token", null)!!
        assertThat(rawAccess).startsWith("enc:v1:")
        assertThat(rawRefresh).startsWith("enc:v1:")
        assertThat(rawAccess).doesNotContain("secret-access-jwt")
        assertThat(rawRefresh).doesNotContain("secret-refresh-token")
        assertThat(storage.getAccessToken()).isEqualTo("secret-access-jwt")
        assertThat(storage.getRefreshToken()).isEqualTo("secret-refresh-token")

        // Simulate legacy unencrypted values on disk -> fail closed and purge prefs
        rawPrefs.edit()
            .putString("access_token", "legacy-plaintext-jwt")
            .putString("refresh_token", "legacy-plaintext-refresh")
            .commit()

        val reloaded = TokenStorage(context, keyProvider)
        assertThat(reloaded.getSession()).isNull()
        assertThat(reloaded.getAccessToken()).isNull()
        assertThat(reloaded.getRefreshToken()).isNull()
        assertThat(rawPrefs.all).isEmpty()
    }

    @Test
    fun updateTokensFailureClearsSessionAndEmitsAuthExpired() = runTest {
        val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var allowKey = true
        val storage = TokenStorage(
            context,
            SecretKeyProvider {
                if (!allowKey) throw KeyStoreException("Keystore locked")
                aesKey
            }
        )
        storage.saveSession(
            StoredSession("access-1", "refresh-1", "u1", "a@b.com", "Alice")
        )

        var expiredEmitted = false
        val job = launch(
            context = kotlinx.coroutines.Dispatchers.Unconfined,
            start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED
        ) {
            storage.authExpiredEvents.first()
            expiredEmitted = true
        }

        allowKey = false
        var error: Throwable? = null
        try {
            storage.updateTokens("new-access", "new-refresh")
        } catch (t: Throwable) {
            error = t
        }

        assertThat(error).isInstanceOf(IllegalStateException::class.java)
        assertThat(storage.getSession()).isNull()
        job.join()
        assertThat(expiredEmitted).isTrue()
    }
}
