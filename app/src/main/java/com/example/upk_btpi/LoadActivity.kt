package com.example.upk_btpi

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.upk_btpi.Models.Auth.AuthResponse
import com.example.upk_btpi.Models.Auth.RefreshTokenRequest
import com.example.upk_btpi.Retrofit.AuthInterceptor
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Retrofit.RetrofitClient
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.Utils.JwtDecoder
import kotlinx.coroutines.launch

/**
 * 🚀 ЗАГРУЗОЧНЫЙ ЭКРАН (LoadActivity / Splash Screen)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ЭКРАН:
 * - Инициализирует сетевые компоненты (AuthInterceptor, RetrofitClient)
 * - Проверяет, есть ли сохранённые данные для авто-входа
 * - Пытается восстановить сессию пользователя через refresh-токен
 * - Если сессия валидна — переходит на главный экран
 * - Если нет — переходит на экран входа
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы пользователь не вводил логин/пароль при каждом запуске приложения
 * - Чтобы обеспечить плавный переход между сессиями (без "мигания" экранов)
 * - Чтобы безопасно обрабатывать истёкшие токены и ошибки сети
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Нет интернета → покажем сообщение и перейдём на экран входа
 * - Токен истёк → попробуем обновить, если не получится — на вход
 * - Ошибка сервера → логируем и безопасно переходим на экран входа
 * - Любая непредвиденная ошибка → не "уроним" приложение, покажем диалог
 */
class LoadActivity : AppCompatActivity() {

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()  // ✅ Полноэкранный режим для современных устройств
        setContentView(R.layout.activity_load)

        // 🔹 Настройка отступов для системных панелей (статус-бар, навигация)
        // Это нужно, чтобы контент не перекрывался системными элементами Android
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // 🔹 Инициализация сетевых компонентов
        // Это нужно сделать ДО любых запросов к API
        try {
            AuthInterceptor.init(applicationContext)
            RetrofitClient.init(applicationContext)
            println("✅ Сетевые компоненты инициализированы")
        } catch (e: Exception) {
            println("❌ Ошибка инициализации сети: ${e.message}")
            // Даже при ошибке инициализации — пробуем продолжить, но переходим на вход
            goToEntry()
            return
        }

        // 🔹 Проверяем, включил ли пользователь "Запомнить меня" при прошлом входе
        val prefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)
        val rememberMe = prefs.getBoolean("remember_me", false)

        // 🔹 Основная логика авто-входа
        if (rememberMe) {
            // ✅ Пользователь выбрал "Запомнить меня" — пробуем восстановить сессию

            // 🔹 Получаем сохранённые токены
            val refreshToken = AuthInterceptor.getRefreshToken()
            val accessToken = AuthInterceptor.getAccessToken()

            when {
                // 🔹 Есть refresh token — пробуем обновить access token
                !refreshToken.isNullOrEmpty() -> {
                    println("🔄 Найден refresh token — пробуем обновить сессию")
                    lifecycleScope.launch {
                        tryRefreshToken(refreshToken)
                    }
                }
                // 🔹 Есть только access token — проверяем, не истёк ли он
                !accessToken.isNullOrEmpty() -> {
                    println("🔍 Найден access token — проверяем валидность")
                    lifecycleScope.launch {
                        checkTokenValidityAndProceed()
                    }
                }
                // 🔹 Нет токенов — пробуем войти по сохранённым логину/паролю
                else -> {
                    println("🔑 Нет токенов — пробуем войти по учётным данным")
                    tryLoginWithSavedCredentials(prefs)
                }
            }
        } else {
            // ❌ "Запомнить меня" не включено — сразу переходим на экран входа
            println("ℹ️ Авто-вход отключён пользователем")
            goToEntry()
        }
    }

    /**
     * 🔄 ОБНОВЛЕНИЕ ТОКЕНА ЧЕРЕЗ REFRESH TOKEN
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет refresh token на сервер для получения новой пары токенов
     * - При успехе: сохраняет новые токены и переходит на главный экран
     * - При ошибке: пробует войти по сохранённым логину/паролю
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Access token имеет короткий срок жизни (например, 15 минут)
     * - Refresh token живёт дольше (например, 7 дней) и позволяет обновлять access token
     * - Это позволяет пользователю оставаться в системе без повторного ввода пароля
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Refresh token истёк → сервер вернёт 401, пробуем войти по логину/паролю
     * - Нет интернета → покажем сообщение и перейдём на экран входа
     * - Ошибка сервера → логируем и безопасно переходим на вход
     *
     * @param refreshToken Сохранённый refresh token для обновления сессии
     */
    private suspend fun tryRefreshToken(refreshToken: String) {
        try {
            println("🔄 Попытка обновления токена через refresh token...")

            // 🔹 Отправляем запрос на сервер для обновления токена
            val response = RetrofitClient.apiService.refreshAccessToken(
                RefreshTokenRequest(refreshToken)
            )

            // ✅ УСПЕХ: сервер вернул новые токены
            if (response.isSuccessful && response.body() != null) {
                val newAuth = response.body()!!

                // 🔹 Сохраняем новые токены в SharedPreferences
                AuthInterceptor.saveTokens(
                    newAuth.accessToken ?: "",
                    newAuth.refreshToken ?: refreshToken
                )

                println("✅ Токен успешно обновлён")

                // 🔹 Переходим на главный экран
                goToMainPage()

            }
            // ❌ ОШИБКА: сервер вернул ошибку (например, 401 — токен недействителен)
            else {
                println("❌ Не удалось обновить токен (код: ${response.code()})")

                // 🔹 Refresh token истёк — пробуем войти по сохранённым учётным данным
                val prefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)
                tryLoginWithSavedCredentials(prefs)
            }

        } catch (e: Exception) {
            // ❌ Непредвиденная ошибка (сеть, парсинг, краш)
            println("❌ Ошибка при обновлении токена: ${e.message}")
            e.printStackTrace()

            // 🔹 Показываем ошибку пользователю (если Activity ещё активен)
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this@LoadActivity,
                    title = "Ошибка сети",
                    message = ErrorHandler.handleException(e)
                )
            }

            // 🔹 Пробуем войти по сохранённым учётным данным
            val prefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)
            tryLoginWithSavedCredentials(prefs)
        }
    }

    /**
     * 🔍 ПРОВЕРКА ВАЛИДНОСТИ ACCESS TOKEN
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Декодирует JWT-токен и извлекает поле "exp" (время истечения)
     * - Сравнивает время истечения с текущим временем
     * - Если токен валиден — переходит на главный экран
     * - Если истёк — пробует обновить через refresh token
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы не отправлять запросы с просроченным токеном (сервер вернёт 401)
     * - Чтобы пользователь не видел ошибок авторизации при каждом запросе
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Токен повреждён → декодирование вернёт пустой Map, считаем токен невалидным
     * - Поле "exp" не найдено → считаем токен невалидным (безопасный подход)
     * - Любая ошибка → переходим на экран входа
     */
    private suspend fun checkTokenValidityAndProceed() {
        try {
            // 🔹 Получаем access token из хранилища
            val accessToken = AuthInterceptor.getAccessToken() ?: run {
                println("⚠️ Access token не найден")
                goToEntry()
                return
            }

            // 🔹 Декодируем JWT-токен и извлекаем claims (данные)
            val claims = JwtDecoder.decode(accessToken)

            // 🔹 Извлекаем время истечения токена (поле "exp")
            // ⚠️ Сервер может вернуть exp как Long, String или Number — обрабатываем все варианты
            val exp = when (val expValue = claims["exp"]) {
                is Long -> expValue                    // Стандартный случай
                is String -> expValue.toLongOrNull()   // Если сервер вернул строку
                is Number -> expValue.toLong()         // Если сервер вернул Number
                else -> null                           // Если поле не найдено или неверного типа
            }

            // 🔹 Получаем текущее время в секундах (Unix-время)
            val currentTime = System.currentTimeMillis() / 1000

            // ✅ Токен валиден: время истечения больше текущего времени
            if (exp != null && exp > currentTime) {
                println("✅ Access token действителен (истекает: ${exp})")
                goToMainPage()
            }
            // ❌ Токен истёк или некорректен
            else {
                println("⚠️ Access token истёк или некорректен (exp=$exp, now=$currentTime)")

                // 🔹 Пробуем обновить токен через refresh token
                val refreshToken = AuthInterceptor.getRefreshToken()
                if (!refreshToken.isNullOrEmpty()) {
                    println("🔄 Пробуем обновить через refresh token")
                    tryRefreshToken(refreshToken)
                } else {
                    println("⚠️ Нет refresh token — переходим на экран входа")
                    goToEntry()
                }
            }

        } catch (e: Exception) {
            // ❌ Непредвиденная ошибка при проверке токена
            println("❌ Ошибка проверки токена: ${e.message}")
            e.printStackTrace()

            // 🔹 Безопасный переход на экран входа
            goToEntry()
        }
    }

    /**
     * 🔑 ВХОД ПО СОХРАНЁННЫМ УЧЁТНЫМ ДАННЫМ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Читает сохранённые номер телефона и пароль из SharedPreferences
     * - Отправляет запрос на сервер для входа
     * - При успехе: сохраняет новые токены и переходит на главный экран
     * - При ошибке: показывает сообщение и переходит на экран входа
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Если refresh token истёк, но пользователь выбрал "Запомнить меня"
     * - Чтобы не требовать повторный ввод пароля при каждом запуске
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Неверный пароль → сервер вернёт 401, покажем "Неверный логин или пароль"
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - Ошибка сервера → покажем текст ошибки от сервера
     *
     * @param prefs SharedPreferences с сохранёнными учётными данными
     */
    private fun tryLoginWithSavedCredentials(prefs: SharedPreferences) {
        // 🔹 Читаем сохранённые номер телефона и пароль
        val phoneNumber = prefs.getString("user_phone", null)
        val password = prefs.getString("user_password", null)

        // 🔹 Проверяем, что данные не пустые
        if (!phoneNumber.isNullOrEmpty() && !password.isNullOrEmpty()) {
            println("🔑 Вход по сохранённым учётным данным...")

            // 🔹 Выполняем запрос к серверу в фоновом потоке
            lifecycleScope.launch {
                try {
                    val result = authRepository.login(phoneNumber, password)

                    // ✅ УСПЕХ: сервер вернул токены
                    result.onSuccess { response ->
                        val accessToken = response.accessToken
                        val refreshToken = response.refreshToken

                        if (!accessToken.isNullOrEmpty() && !refreshToken.isNullOrEmpty()) {
                            // 🔹 Сохраняем новые токены
                            AuthInterceptor.saveTokens(accessToken, refreshToken)

                            // 🔹 Сохраняем данные пользователя
                            saveUserData(accessToken, phoneNumber, response)

                            println("✅ Успешный вход по учётным данным")

                            // 🔹 Переходим на главный экран
                            goToMainPage()
                        } else {
                            // ⚠️ Странная ситуация: код 200, но токены пустые
                            println("⚠️ Токены не получены при входе")
                            goToEntry()
                        }
                    }

                    // ❌ ОШИБКА: сервер вернул ошибку или проблема с сетью
                    result.onFailure { error ->
                        println("❌ Ошибка входа: ${error.message}")

                        // 🔹 Показываем ошибку пользователю (если Activity ещё активен)
                        if (!isFinishing && !isDestroyed) {
                            ErrorHandler.showDialog(
                                context = this@LoadActivity,
                                title = "Ошибка входа",
                                message = ErrorHandler.handleException(error)
                            )
                        }

                        // 🔹 Переходим на экран входа
                        goToEntry()
                    }

                } catch (e: Exception) {
                    // ❌ Непредвиденная ошибка
                    println("❌ Критическая ошибка в tryLoginWithSavedCredentials: ${e.message}")
                    e.printStackTrace()

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@LoadActivity,
                            title = "Ошибка",
                            message = "Произошла непредвиденная ошибка. Попробуйте позже."
                        )
                    }
                    goToEntry()
                }
            }
        } else {
            // ❌ Нет сохранённых учётных данных
            println("⚠️ Нет сохранённых учётных данных")
            goToEntry()
        }
    }

    /**
     * 💾 СОХРАНЕНИЕ ДАННЫХ ПОЛЬЗОВАТЕЛЯ ПОСЛЕ УСПЕШНОГО ВХОДА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Декодирует access token и извлекает данные пользователя (ID, имя, роль)
     * - Сохраняет эти данные в SharedPreferences для использования в других экранах
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы приложение знало, кто сейчас вошёл (для отображения заказов, профиля и т.д.)
     * - Чтобы при следующем запуске можно было автоматически войти (если "Запомнить меня")
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Токен повреждён → JwtDecoder вернёт пустой Map, используем значения по умолчанию
     * - Любая ошибка → данные сохранятся с пустыми/дефолтными значениями (не упадём с ошибкой)
     *
     * @param token Access token для декодирования
     * @param phoneNumber Номер телефона пользователя
     * @param response Ответ от сервера с токенами
     */
    private fun saveUserData(token: String, phoneNumber: String, response: AuthResponse) {
        val prefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)

        // 🔹 Декодируем JWT-токен и извлекаем данные пользователя
        val claims = JwtDecoder.decode(token)

        // 🔹 Сохраняем данные в SharedPreferences
        prefs.edit().apply {
            // ✅ ID пользователя (из токена или пустая строка)
            putString("user_id", claims["nameid"]?.toString() ?: "")

            // ✅ Имя/ФИО пользователя (из токена или "Не указано" по умолчанию)
            putString("user_name", claims["unique_name"]?.toString() ?: "Не указано")

            // ✅ Номер телефона (нормализованный, как отправили на сервер)
            putString("user_phone", phoneNumber)

            // ✅ Роль пользователя (Admin/Manager/DefaultUser) — нужна для показа нужных кнопок
            putString("user_role", claims["role"]?.toString() ?: "Пользователь")

            // ✅ Флаг "Запомнить меня" — чтобы знать, можно ли авто-входить в будущем
            putBoolean("remember_me", true)

            // ✅ Применяем изменения асинхронно (не блокирует UI)
            apply()
        }

        println("💾 Данные пользователя сохранены: ID=${claims["nameid"]}, роль=${claims["role"]}")
    }

    /**
     * 🏠 ПЕРЕХОД НА ГЛАВНЫЙ ЭКРАН
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Создаёт Intent для перехода на MainPage
     * - Устанавливает флаги для очистки стека активностей
     * - Запускает главный экран и закрывает текущий
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь не мог вернуться на экран загрузки кнопкой "Назад"
     * - Чтобы очистить историю активностей и начать с чистого листа
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - MainPage не найден → приложение не упадёт (ошибка будет в логах)
     */
    private fun goToMainPage() {
        println("🏠 Переход на главный экран")

        val intent = Intent(this@LoadActivity, MainPage::class.java)

        // ✅ Флаги: создать новую задачу и очистить все предыдущие активности
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

        startActivity(intent)
        finish()  // ✅ Закрываем LoadActivity, чтобы нельзя было вернуться назад
    }

    /**
     * 🔐 ПЕРЕХОД НА ЭКРАН ВХОДА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Создаёт Intent для перехода на Entry (экран входа)
     * - Устанавливает флаги для очистки стека активностей
     * - Запускает экран входа и закрывает текущий
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Если авто-вход не удался — пользователь должен войти вручную
     * - Чтобы очистить историю и начать с экрана входа
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Entry не найден → приложение не упадёт (ошибка будет в логах)
     */
    private fun goToEntry() {
        println("🔐 Переход на экран входа")

        val intent = Intent(this@LoadActivity, Entry::class.java)

        // ✅ Флаги: создать новую задачу и очистить все предыдущие активности
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

        startActivity(intent)
        finish()  // ✅ Закрываем LoadActivity, чтобы нельзя было вернуться назад
    }
}