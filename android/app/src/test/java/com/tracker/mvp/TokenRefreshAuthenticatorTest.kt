package com.tracker.mvp

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.prefs.SecretKeyProvider
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.AuthInterceptor
import com.tracker.mvp.data.remote.AuthRefreshApi
import com.tracker.mvp.data.remote.TokenRefreshAuthenticator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TokenRefreshAuthenticatorTest {

    private lateinit var server: MockWebServer
    private lateinit var tokenStorage: TokenStorage
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        server = MockWebServer()
        server.start()

        val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        tokenStorage = TokenStorage(context, SecretKeyProvider { aesKey })
        tokenStorage.saveSession(
            StoredSession("expired-access", "valid-refresh", "u1", "a@b.com", "Alice")
        )

        val json = Json { ignoreUnknownKeys = true }
        val refreshApi = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(OkHttpClient())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(AuthRefreshApi::class.java)

        client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(tokenStorage))
            .authenticator(TokenRefreshAuthenticator(tokenStorage, refreshApi))
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun refreshesTokenOn401AndRetriesOriginalRequest() {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"accessToken":"fresh-access","refreshToken":"fresh-refresh","expiresInSeconds":900}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val response = client.newCall(
            Request.Builder().url(server.url("/api/v1/expenses")).build()
        ).execute()

        assertThat(response.code).isEqualTo(200)
        assertThat(tokenStorage.getAccessToken()).isEqualTo("fresh-access")
        assertThat(tokenStorage.getRefreshToken()).isEqualTo("fresh-refresh")
        assertThat(server.requestCount).isEqualTo(3)
    }

    @Test
    fun clearsSessionAndEmitsAuthExpiredWhenRefreshReturns401() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401))

        var expiredReceived = false
        val job = launch(
            context = kotlinx.coroutines.Dispatchers.Unconfined,
            start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED
        ) {
            tokenStorage.authExpiredEvents.first()
            expiredReceived = true
        }

        val response = client.newCall(
            Request.Builder().url(server.url("/api/v1/expenses")).build()
        ).execute()

        assertThat(response.code).isEqualTo(401)
        assertThat(tokenStorage.getSession()).isNull()
        job.join()
        assertThat(expiredReceived).isTrue()
    }
}
