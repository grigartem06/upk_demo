package com.example.upk_btpi.Retrofit

import android.content.Context
import android.content.SharedPreferences
import okhttp3.Interceptor
import okhttp3.Response
import android.util.Log

class AuthInterceptor(private val context: Context) : Interceptor {

    companion object {
        private const val PREF_NAME = "auth_prefs"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val TAG = "AuthInterceptor"

        // ✅ ЕДИНСТВЕННЫЙ источник prefs
        private var prefs: SharedPreferences? = null

        // ✅ Инициализация (вызвать в Application)
        fun init(context: Context) {
            prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        }

        // ✅ ЕДИНСТВЕННЫЙ метод saveTokens - в companion object
        fun saveTokens(accessToken: String, refreshToken: String) {
            prefs?.edit()?.apply {
                putString(KEY_ACCESS_TOKEN, accessToken)
                putString(KEY_REFRESH_TOKEN, refreshToken)
                apply()
            }
            Log.d(TAG, "✅ Токены сохранены")
        }

        fun getAccessToken(): String? = prefs?.getString(KEY_ACCESS_TOKEN, null)
        fun getRefreshToken(): String? = prefs?.getString(KEY_REFRESH_TOKEN, null)

        fun clearTokens() {
            prefs?.edit()?.clear()?.apply()
            Log.d(TAG, "🧹 Токены очищены")
        }
    }

    // ✅ Список эндпоинтов, которые НЕ требуют токена
    private val authEndpoints = listOf(
        "/api/Auth/login",
        "/api/Auth/register",
        "/api/Auth/refresh"
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val path = originalRequest.url.encodedPath

        // 🔹 Пропускаем эндпоинты аутентификации (без токена)
        if (authEndpoints.any { path.contains(it, ignoreCase = true) }) {
            Log.d(TAG, "⏭️ Пропускаем auth-эндпоинт: $path")
            return chain.proceed(originalRequest)
        }

        // 🔹 Получаем access token
        val token = getAccessToken()

        // 🔹 Если токена нет — возвращаем запрос как есть (сервер вернёт 401)
        if (token.isNullOrEmpty()) {
            Log.w(TAG, "⚠️ Токен пустой для запроса: $path")
            return chain.proceed(originalRequest)
        }

        // 🔹 Добавляем Authorization header
        val requestWithAuth = originalRequest.newBuilder()
            .addHeader("Authorization", "Bearer $token")
            .build()

        Log.d(TAG, "🔐 Добавлен токен для: $path")
        return chain.proceed(requestWithAuth)
    }
}