package com.example.upk_btpi.Retrofit

import com.example.upk_btpi.Models.Auth.RefreshTokenRequest
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.Retrofit

/**
 * 🔁 INTERCEPTOR ДЛЯ ОБНОВЛЕНИЯ ACCESS TOKEN
 *
 * ✅ ЧТО ДЕЛАЕТ:
 * - Перехватывает ответы с кодом 401 (Unauthorized)
 * - Автоматически пытается обновить токен через refresh token
 * - Повторяет оригинальный запрос с новым токеном
 * - Queue'ит параллельные запросы во время refresh
 *
 * ✅ ЧТО НЕ ДЕЛАЕТ:
 * - НЕ обрабатывает auth-эндпоинты (/api/Auth/login, /register, /refresh)
 * - НЕ пытается refresh если refresh token отсутствует
 */
class RefreshInterceptor(
    private val retrofit: Retrofit,
    private val authInterceptor: AuthInterceptor
) : Interceptor {

    private var isRefreshing = false
    private val pendingRequests: MutableList<() -> Unit> = mutableListOf()

    // ✅ Список эндпоинтов, которые НЕ требуют обработки 401
    private val authEndpoints = listOf(
        "/api/Auth/login",
        "/api/Auth/register",
        "/api/Auth/refresh"
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath

        // 🔹 Пропускаем auth-эндпоинты (они не требуют токена)
        if (authEndpoints.any { path.contains(it, ignoreCase = true) }) {
            println("🔐 Auth endpoint: $path — skipping refresh logic")
            return chain.proceed(request)
        }

        var response = chain.proceed(request)

        println("📡 Response code: ${response.code} for $path")

        // 🔹 Обрабатываем только 401 от защищённых эндпоинтов
        if (response.code == 401) {
            println("⚠️ 401 Unauthorized detected! Trying to refresh token...")

            // ✅ Закрываем response перед retry
            response.close()

            synchronized(this) {
                if (!isRefreshing) {
                    isRefreshing = true
                    val newToken = runBlocking { refreshAccessToken() }
                    isRefreshing = false

                    if (newToken != null) {
                        println("✅ Token refreshed, retrying ${pendingRequests.size} pending requests")
                        pendingRequests.forEach { it() }
                        pendingRequests.clear()

                        val newRequest = request.newBuilder()
                            .addHeader("Authorization", "Bearer $newToken")
                            .build()
                        return chain.proceed(newRequest)
                    } else {
                        println("❌ Failed to refresh token, clearing tokens")
                        AuthInterceptor.clearTokens()
                    }
                } else {
                    println("⏳ Refresh in progress, queuing request: $path")
                    pendingRequests.add {
                        val token = AuthInterceptor.getAccessToken()
                        if (!token.isNullOrEmpty()) {
                            val newRequest = request.newBuilder()
                                .addHeader("Authorization", "Bearer $token")
                                .build()
                            chain.proceed(newRequest)
                        } else {
                            // Если токена нет — выполняем оригинальный запрос (вернёт 401)
                            chain.proceed(request)
                        }
                    }
                }
            }
        }

        return response
    }

    private suspend fun refreshAccessToken(): String? {
        return try {
            println("🔄 Refreshing access token...")

            val refreshToken = AuthInterceptor.getRefreshToken()
                ?: run {
                    println("⚠️ Refresh token not found")
                    return null
                }

            val apiService = retrofit.create(ApiService::class.java)
            val response = apiService.refreshAccessToken(
                RefreshTokenRequest(refreshToken)
            )

            if (response.isSuccessful && response.body() != null) {
                val newAuth = response.body()!!
                val newAccessToken = newAuth.accessToken
                val newRefreshToken = newAuth.refreshToken ?: refreshToken

                if (!newAccessToken.isNullOrEmpty()) {
                    AuthInterceptor.saveTokens(newAccessToken, newRefreshToken)
                    println("✅ New tokens saved")
                    newAccessToken
                } else {
                    println("❌ Empty tokens in refresh response")
                    null
                }
            } else {
                val errorBody = try {
                    response.errorBody()?.string()
                } catch (e: Exception) {
                    null
                }
                println("❌ Refresh failed: ${response.code()} - $errorBody")
                null
            }

        } catch (e: Exception) {
            println("❌ Exception in refreshAccessToken: ${e.message}")
            e.printStackTrace()
            null
        }
    }
}