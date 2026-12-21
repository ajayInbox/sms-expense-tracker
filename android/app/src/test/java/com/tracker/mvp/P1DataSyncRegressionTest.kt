package com.tracker.mvp

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.entity.ExpenseSyncState
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.prefs.SecretKeyProvider
import com.tracker.mvp.data.local.prefs.StoredSession
import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.AuthRefreshApi
import com.tracker.mvp.data.remote.TokenRefreshAuthenticator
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
import java.security.KeyStoreException
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class P1DataSyncRegressionTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("secure_token_storage", Context.MODE_PRIVATE)
            .edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun markSyncedIfUnchangedPreservesConcurrentEditAndReassignSkipsPendingDelete() = runTest {
        val dao = db.expenseDao()
        val exp = LocalExpenseEntity(
            id = "exp-race-1",
            smsFingerprint = null,
            status = "CONFIRMED",
            source = "MANUAL",
            amountPaise = 10000L,
            currency = "INR",
            direction = "DEBIT",
            merchant = "Swiggy",
            paymentInstrument = "UPI",
            accountLast4 = "1234",
            categoryId = "cat_custom",
            occurredAtEpochMs = 1000L,
            parserRuleKey = null,
            parseConfidence = "HIGH",
            notes = null,
            deleted = false,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
            rawSmsSender = null,
            rawSmsBody = null,
            syncState = ExpenseSyncState.PENDING_UPDATE,
            syncError = null
        )
        dao.upsert(exp)

        // Simulate concurrent user edit while upload of updatedAt=1000L was in flight
        dao.upsert(exp.copy(merchant = "Swiggy Instamart", updatedAtEpochMs = 2000L))
        val updatedRows = dao.markSyncedIfUnchanged(exp.id, 1000L, ExpenseSyncState.PENDING_UPDATE)
        assertThat(updatedRows).isEqualTo(0)
        assertThat(dao.getById(exp.id)?.syncState).isEqualTo(ExpenseSyncState.PENDING_UPDATE)

        // Now mark with the current timestamp -> succeeds
        assertThat(dao.markSyncedIfUnchanged(exp.id, 2000L, ExpenseSyncState.PENDING_UPDATE)).isEqualTo(1)
        assertThat(dao.getById(exp.id)?.syncState).isEqualTo(ExpenseSyncState.SYNCED)

        // PENDING_DELETE row must NOT be converted to PENDING_UPDATE on category deletion
        val delExp = exp.copy(
            id = "exp-del-1",
            deleted = true,
            syncState = ExpenseSyncState.PENDING_DELETE
        )
        dao.upsert(delExp)
        dao.reassignCategoryToOther("cat_custom", 3000L)
        assertThat(dao.getById("exp-del-1")?.syncState).isEqualTo(ExpenseSyncState.PENDING_DELETE)
        assertThat(dao.getById("exp-del-1")?.categoryId).isEqualTo("cat_custom")
    }

    @Test
    fun tokenRefreshAuthenticatorClearsSessionOn403AndSkipsLogout() {
        val server = MockWebServer()
        server.start()
        try {
            val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val storage = TokenStorage(context, SecretKeyProvider { aesKey })
            storage.saveSession(StoredSession("access-old", "refresh-1", "u1", "u@test.com", "User"))

            val json = Json { ignoreUnknownKeys = true }
            val refreshApi = Retrofit.Builder()
                .baseUrl(server.url("/"))
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(AuthRefreshApi::class.java)

            val client = OkHttpClient.Builder()
                .addInterceptor(com.tracker.mvp.data.remote.AuthInterceptor(storage))
                .authenticator(TokenRefreshAuthenticator(storage, refreshApi))
                .build()

            // /auth/logout returning 401 must NOT trigger refresh or clear session
            server.enqueue(MockResponse().setResponseCode(401))
            val logoutResp = client.newCall(
                Request.Builder().url(server.url("/api/v1/auth/logout")).build()
            ).execute()
            assertThat(logoutResp.code).isEqualTo(401)
            assertThat(server.requestCount).isEqualTo(1)
            assertThat(storage.getSession()).isNotNull()

            // Normal API 401 followed by refresh 403 MUST clear session
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setResponseCode(403))
            val apiResp = client.newCall(
                Request.Builder().url(server.url("/api/v1/expenses")).build()
            ).execute()
            assertThat(apiResp.code).isEqualTo(401)
            assertThat(storage.getSession()).isNull()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun tokenStoragePreservesPrefsOnTransientKeystoreError() {
        val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var transientFailure = false
        val storage = TokenStorage(
            context,
            SecretKeyProvider {
                if (transientFailure) throw KeyStoreException("Temporary KeyStore IPC hiccup")
                aesKey
            }
        )
        storage.saveSession(StoredSession("access-1", "refresh-1", "u1", "a@b.com", "Alice"))
        val rawPrefs = context.getSharedPreferences("secure_token_storage", Context.MODE_PRIVATE)
        assertThat(rawPrefs.all).isNotEmpty()

        // Reload while KeyStore throws transient exception -> session returns null, but prefs are NOT wiped
        transientFailure = true
        val reloaded = TokenStorage(
            context,
            SecretKeyProvider {
                if (transientFailure) throw KeyStoreException("Temporary KeyStore IPC hiccup")
                aesKey
            }
        )
        assertThat(reloaded.getSession()).isNull()
        assertThat(rawPrefs.all).isNotEmpty()
    }
}
