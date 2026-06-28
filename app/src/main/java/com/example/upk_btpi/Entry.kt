package com.example.upk_btpi

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.upk_btpi.Models.Auth.AuthResponse
import com.example.upk_btpi.Retrofit.AuthInterceptor
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.Utils.JwtDecoder
import com.example.upk_btpi.Utils.PhoneFormatter  // ✅ Импорт форматировщика телефона
import com.example.upk_btpi.databinding.ActivityEntryBinding
import kotlinx.coroutines.launch

/**
 * 🔐 ЭКРАН ВХОДА В ПРИЛОЖЕНИЕ (Entry)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ЭКРАН:
 * - Позволяет пользователю войти в систему по номеру телефона и паролю
 * - Сохраняет данные пользователя после успешного входа
 * - Перенаправляет на главный экран после авторизации
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы только зарегистрированные пользователи могли пользоваться приложением
 * - Чтобы система знала, кто сейчас вошёл (для отображения заказов, профиля и т.д.)
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Неверный пароль/телефон → покажем "Неверный номер телефона или пароль"
 * - Нет интернета → покажем "Нет подключения к интернету"
 * - Сервер недоступен → покажем "Сервер временно недоступен"
 * - Любая другая ошибка → покажем понятное сообщение через ErrorHandler
 */
class Entry : AppCompatActivity() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    private lateinit var binding: ActivityEntryBinding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()  // ✅ Полноэкранный режим

        // 🔹 Инициализация привязки к интерфейсу
        binding = ActivityEntryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Кнопка "Зарегистрироваться" → переход на экран регистрации
        binding.buttonGoToRegistrtion.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
            finish()  // ✅ Закрываем текущий экран, чтобы нельзя было вернуться назад
        }

        // 🔹 Кнопка "Войти" → обработка входа в систему
        binding.buttonInput.setOnClickListener {
            // 🔹 Получаем данные из полей ввода
            val phoneNumber = binding.editTextText2.text.toString().trim()
            val password = binding.editTextTextPassword3.text.toString()

            // 🔹 Валидация: проверяем, что поля не пустые
            if (phoneNumber.isEmpty()) {
                binding.editTextText2.error = "Введите номер телефона"
                binding.editTextText2.requestFocus()  // ✅ Возвращаем фокус на поле
                return@setOnClickListener
            }
            if (password.isEmpty()) {
                binding.editTextTextPassword3.error = "Введите пароль"
                binding.editTextTextPassword3.requestFocus()
                return@setOnClickListener
            }

            // 🔹 Валидация: проверяем формат номера телефона
            if (!PhoneFormatter.isValidRussianPhone(phoneNumber)) {
                binding.editTextText2.error = "Формат: +79991234567 или 89991234567"
                binding.editTextText2.requestFocus()
                return@setOnClickListener
            }

            // ✅ Все проверки пройдены — выполняем вход
            LogIn(phoneNumber, password, binding.switch1.isChecked)
        }
    }

    /**
     * 🔑 ФУНКЦИЯ ВХОДА В СИСТЕМУ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Нормализует номер телефона к формату +7XXXXXXXXXX
     * - Отправляет запрос на сервер с телефоном и паролем
     * - При успехе: сохраняет токены и данные пользователя, переходит на главный экран
     * - При ошибке: показывает понятное сообщение и разблокирует кнопку
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог получить доступ к своему аккаунту
     * - Чтобы приложение получило токены для дальнейших запросов к API
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Ошибка сети → покажем "Нет подключения к интернету"
     * - Неверные данные → покажем "Неверный номер телефона или пароль"
     * - Сервер вернул ошибку → покажем текст ошибки от сервера
     * - Любая другая ошибка → обработаем через ErrorHandler и покажем диалог
     *
     * @param phoneNumber Номер телефона (в любом формате: +7..., 8..., 7...)
     * @param password Пароль пользователя
     * @param rememberMe Флаг "Запомнить меня" — если true, сохраняем данные для авто-входа
     */
    private fun LogIn(phoneNumber: String, password: String, rememberMe: Boolean) {
        // 🔹 Блокируем кнопку, чтобы пользователь не нажал дважды
        binding.buttonInput.isEnabled = false
        binding.buttonInput.text = "Вход..."

        // 🔹 Нормализуем номер телефона: 89991234567 → +79991234567
        // Это нужно, чтобы сервер всегда получал номер в едином формате
        val normalizedPhone = PhoneFormatter.normalize(phoneNumber)
        println("📱 Вход: исходный='$phoneNumber', нормализованный='$normalizedPhone'")

        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        lifecycleScope.launch {
            try {

                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.login(normalizedPhone, password)

                // ✅ УСПЕХ: сервер вернул токены
                result.onSuccess { response ->
                    val accessToken = response.accessToken
                    val refreshToken = response.refreshToken

                    // 🔹 Проверяем, что токены не пустые
                    if (!accessToken.isNullOrEmpty() && !refreshToken.isNullOrEmpty()) {

                        // 🔹 Логируем для отладки (видно в Logcat)
                        println("✅ Успешный вход: access=${accessToken.take(20)}..., refresh=${refreshToken.take(20)}...")

                        // 🔹 Сохраняем токены в SharedPreferences
                        // Они будут использоваться для авторизации всех последующих запросов
                        AuthInterceptor.saveTokens(accessToken, refreshToken)

                        // 🔹 Сохраняем данные пользователя (ID, имя, роль и т.д.)
                        saveUserData(response, normalizedPhone, password, rememberMe)

                        // 🔹 Переходим на главный экран приложения
                        val intent = Intent(this@Entry, MainPage::class.java)
                        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        startActivity(intent)
                        finish()  // ✅ Закрываем экран входа, чтобы нельзя было вернуться назад

                    } else {
                        // ⚠️ Странная ситуация: код 200, но токены пустые
                        println("⚠️ Токены пустые в ответе сервера")

                        // 🔹 Показываем ошибку через ErrorHandler (если Activity ещё активен)
                        if (!isFinishing && !isDestroyed) {
                            ErrorHandler.showDialog(
                                context = this@Entry,
                                title = "Ошибка входа",
                                message = "Сервер вернул пустые токены. Попробуйте позже."
                            )
                        }

                        // 🔹 Разблокируем кнопку для повторной попытки
                        binding.buttonInput.isEnabled = true
                        binding.buttonInput.text = "Войти"
                    }
                }

                // ❌ ОШИБКА: сервер вернул ошибку или произошла проблема с сетью
                result.onFailure { error ->
                    println("❌ Ошибка входа: ${error.message}")

                    // 🔹 Получаем понятное сообщение об ошибке через ErrorHandler
                    val errorMessage = ErrorHandler.handleException(error)

                    // 🔹 Показываем диалог с ошибкой (если Activity ещё активен)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@Entry,
                            title = "Ошибка входа",
                            message = errorMessage
                        )
                    }

                    // 🔹 Разблокируем кнопку для повторной попытки
                    binding.buttonInput.isEnabled = true
                    binding.buttonInput.text = "Войти"
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (например, краш приложения)
                println("❌ Критическая ошибка в LogIn: ${e.message}")
                e.printStackTrace()

                // 🔹 Показываем общее сообщение об ошибке
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@Entry,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }

                // 🔹 Разблокируем кнопку
                binding.buttonInput.isEnabled = true
                binding.buttonInput.text = "Войти"
            }
        }
    }

    /**
     * 💾 СОХРАНЕНИЕ ДАННЫХ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Расшифровывает JWT-токен и извлекает из него данные пользователя (ID, имя, роль)
     * - Сохраняет эти данные в SharedPreferences для использования в других экранах
     * - При включённом "Запомнить меня" — сохраняет пароль для авто-входа в будущем
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы приложение знало, кто сейчас вошёл (для отображения заказов, профиля и т.д.)
     * - Чтобы при следующем запуске можно было автоматически войти (если пользователь выбрал "Запомнить меня")
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Токен повреждён → JwtDecoder вернёт пустой Map, используем значения по умолчанию
     * - Любая ошибка → данные сохранятся с пустыми/дефолтными значениями (не упадём с ошибкой)
     *
     * @param response Ответ от сервера с токенами
     * @param phoneNumber Нормализованный номер телефона
     * @param password Пароль (сохраняется только если rememberMe = true)
     * @param rememberMe Флаг "Запомнить меня"
     */
    private fun saveUserData(
        response: AuthResponse,
        phoneNumber: String,
        password: String,
        rememberMe: Boolean
    ) {
        // 🔹 Получаем SharedPreferences для хранения данных
        val prefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)

        // 🔹 Расшифровываем access-токен и извлекаем данные пользователя
        // JWT-токен содержит: userId, имя, роль и другую информацию
        val claims = JwtDecoder.decode(response.accessToken ?: "")

        // 🔹 Сохраняем данные в SharedPreferences
        prefs.edit().apply {
            // ✅ ID пользователя (из токена или пустая строка)
            putString("user_id", claims["nameid"]?.toString() ?: "")

            // ✅ Имя/ФИО пользователя (из токена или "Пользователь" по умолчанию)
            putString("user_name", claims["unique_name"]?.toString() ?: "Пользователь")

            // ✅ Номер телефона (нормализованный, как отправили на сервер)
            putString("user_phone", phoneNumber)

            // ✅ Роль пользователя (Admin/Manager/DefaultUser) — нужна для показа нужных кнопок
            putString("user_role", claims["role"]?.toString() ?: "DefaultUser")

            // ✅ "Запомнить меня": сохраняем пароль только если пользователь выбрал эту опцию
            if (rememberMe) {
                putBoolean("remember_me", true)
                // ⚠️ ВНИМАНИЕ: в реальном приложении пароль нужно шифровать перед сохранением!
                putString("user_password", password)
                println("🔐 Пароль сохранён для авто-входа")
            } else {
                putBoolean("remember_me", false)
                remove("user_password")  // ✅ Удаляем пароль, если "Запомнить меня" выключен
                println("🔐 Пароль не сохранён")
            }

            // ✅ Применяем изменения (асинхронно, не блокирует UI)
            apply()
        }

        println("💾 Данные пользователя сохранены: ID=${claims["nameid"]}, роль=${claims["role"]}")
    }
}