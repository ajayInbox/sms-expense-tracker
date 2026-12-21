package com.tracker.mvp.data.remote

import com.tracker.mvp.data.local.prefs.TokenStorage
import com.tracker.mvp.data.remote.dto.RefreshRequestDto
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TokenRefreshAuthenticator @Inject constructor(
    private val tokenStorage: TokenStorage,
    private val authRefreshApi: AuthRefreshApi
) : Authenticator {

    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 2) {
            return null
        }

        val path = response.request.url.encodedPath
        if (path.endsWith("/auth/login") ||
            path.endsWith("/auth/register") ||
            path.endsWith("/auth/refresh") ||
            path.endsWith("/auth/logout")
        ) {
            return null
        }

        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim()

        synchronized(lock) {
            val latestToken = tokenStorage.getAccessToken()
            if (!latestToken.isNullOrBlank() && latestToken != failedToken) {
                return response.request.newBuilder()
                    .header("Authorization", "Bearer $latestToken")
                    .build()
            }

            val refreshToken = tokenStorage.getRefreshToken()
            if (refreshToken.isNullOrBlank()) {
                tokenStorage.clear(emitExpired = true)
                return null
            }

            return try {
                val refreshResponse = authRefreshApi.refreshSync(RefreshRequestDto(refreshToken)).execute()
                if (refreshResponse.isSuccessful) {
                    val body = refreshResponse.body()
                    if (body != null) {
                        tokenStorage.updateTokens(body.accessToken, body.refreshToken)
                        response.request.newBuilder()
                            .header("Authorization", "Bearer ${body.accessToken}")
                            .build()
                    } else {
                        tokenStorage.clear(emitExpired = true)
                        null
                    }
                } else {
                    if (refreshResponse.code() in listOf(400, 401, 403)) {
                        tokenStorage.clear(emitExpired = true)
                    }
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
