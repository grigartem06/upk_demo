// Utils/ErrorHandler.kt
package com.example.upk_btpi.Utils

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.appcompat.app.AlertDialog
import com.example.upk_btpi.R
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import org.json.JSONObject
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ErrorHandler {

    /**
     * Показывает AlertDialog с ошибкой
     * @param context любой Context (Activity, Fragment, Application)
     * @param title заголовок диалога
     * @param message текст ошибки
     * @param onPositive действие при нажатии "OK"
     */
    fun showDialog(
        context: Context,
        title: String = "Ошибка",
        message: String,
        onPositive: (() -> Unit)? = null
    ) {
        // ✅ Получаем Activity из Context (для показа диалога)
        val activity = getActivityFromContext(context) ?: return

        // ✅ Проверяем, что Activity ещё активен (предотвращаем WindowLeaked)
        if (activity.isFinishing || activity.isDestroyed) {
            return
        }

        // ✅ Показываем диалог на главном потоке
        activity.runOnUiThread {
            try {
                AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> onPositive?.invoke() }
                    .setCancelable(true)
                    .show()
            } catch (e: Exception) {
                // Если диалог не удалось показать — логируем
                println("❌ Не удалось показать диалог: ${e.message}")
            }
        }
    }

    /**
     * Обрабатывает ответ Retrofit и возвращает понятное сообщение об ошибке
     */
    fun handleApiError(response: Response<*>): String {
        return try {
            val code = response.code()
            val errorBody = response.errorBody()?.string() ?: "Неизвестная ошибка"

            when (code) {
                400 -> "Неверные данные. Проверьте заполненные поля."
                401 -> "Неавторизован. Пожалуйста, войдите в систему."
                403 -> "Доступ запрещён. Недостаточно прав."
                404 -> "Ресурс не найден."
                409 -> "Конфликт данных. Возможно, запись уже существует."
                422 -> parseValidationError(errorBody)
                500 -> "Ошибка сервера. Попробуйте позже."
                502, 503, 504 -> "Сервер временно недоступен."
                else -> {
                    // Пробуем распарсить JSON ошибки
                    tryParseJsonError(errorBody) ?: "Ошибка $code: $errorBody"
                }
            }
        } catch (e: Exception) {
            "Не удалось обработать ошибку: ${e.message}"
        }
    }

    /**
     * Обрабатывает исключения (сеть, таймаут, парсинг и т.д.)
     */
    fun handleException(error: Throwable): String {
        return when (error) {
            is UnknownHostException -> "Нет подключения к интернету. Проверьте сеть."
            is SocketTimeoutException -> "Превышено время ожидания ответа сервера."
            is IOException -> "Ошибка сети. Проверьте подключение."
            is JsonSyntaxException -> "Ошибка формата данных. Попробуйте позже."
            is IllegalStateException -> error.message ?: "Неизвестная ошибка"
            else -> error.message ?: "Неизвестная ошибка"
        }
    }

    /**
     * Универсальный метод: показать ошибку из Result
     */
    fun <T> showResultError(
        context: Context,
        result: Result<T>,
        customMessage: String? = null
    ) {
        result.onFailure { error ->
            val message = customMessage ?: handleException(error)
            showDialog(context, message = message)
        }
    }

    /**
     * Парсит ошибку валидации (422 Unprocessable Entity)
     */
    private fun parseValidationError(errorBody: String): String {
        return try {
            val json = JSONObject(errorBody)
            val errors = json.optJSONObject("errors")
            if (errors != null) {
                val messages = mutableListOf<String>()
                errors.keys().forEach { field ->
                    val fieldErrors = errors.optJSONArray(field)
                    if (fieldErrors != null && fieldErrors.length() > 0) {
                        messages.add(fieldErrors.getString(0))
                    }
                }
                if (messages.isNotEmpty()) {
                    return messages.joinToString("\n• ", prefix = "• ")
                }
            }
            json.optString("message") ?: "Ошибка валидации"
        } catch (e: Exception) {
            "Ошибка валидации"
        }
    }

    /**
     * Пытается извлечь сообщение из JSON-ошибки
     */
    private fun tryParseJsonError(errorBody: String): String? {
        return try {
            val json = JSONObject(errorBody)
            json.optString("message")
                ?: json.optString("error")
                ?: json.optString("title")
                ?: errorBody.take(100) // Обрезаем длинные ответы
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Извлекает Activity из Context (работает для Activity, Fragment, ContextWrapper)
     */
    private fun getActivityFromContext(context: Context): Activity? {
        return when (context) {
            is Activity -> context
            is ContextWrapper -> getActivityFromContext(context.baseContext)
            else -> null
        }
    }

    /**
     * Быстрая проверка: показать диалог только если контекст валиден
     */
    fun showIfValid(context: Context, message: String, title: String = "Ошибка") {
        if (context is Activity && !context.isFinishing && !context.isDestroyed) {
            showDialog(context, title, message)
        }
    }
}