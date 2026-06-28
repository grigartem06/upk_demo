package com.example.upk_btpi

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.Utils.PhoneFormatter  // ✅ Импорт форматировщика телефона
import com.example.upk_btpi.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

/**
 * 📝 ЭКРАН РЕГИСТРАЦИИ НОВОГО ПОЛЬЗОВАТЕЛЯ (MainActivity)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ЭКРАН:
 * - Позволяет новому пользователю создать аккаунт в системе
 * - Проверяет введённые данные (ФИО, телефон, пароль) на корректность
 * - Отправляет данные на сервер для создания учётной записи
 * - При успехе — переходит на экран входа
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы новые пользователи могли получить доступ к приложению
 * - Чтобы система знала, кто регистрируется (для персонализации и заказов)
 * - Чтобы предотвратить создание аккаунтов с некорректными данными
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Неверный формат телефона → покажем подсказку прямо в поле ввода
 * - Слабый пароль → покажем "Минимум 6 символов"
 * - Пароли не совпадают → подсветим поле подтверждения
 * - Ошибка сети → покажем "Нет подключения к интернету"
 * - Пользователь уже существует → покажем "Такой номер уже зарегистрирован"
 * - Любая другая ошибка → обработаем через ErrorHandler и покажем диалог
 */
class MainActivity : AppCompatActivity() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    // lateinit var означает: "будет инициализировано позже, но обязательно до использования"
    private lateinit var binding: ActivityMainBinding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()  // ✅ Полноэкранный режим для современных устройств

        // 🔹 Инициализация привязки к интерфейсу
        // inflate() создаёт View из XML-разметки ActivityMain
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Кнопка "Зарегистрироваться" — обработка нажатия
        binding.button.setOnClickListener {
            // 🔹 Считываем данные из полей ввода
            val fio = binding.editTextText.text.toString().trim()
            val password = binding.editTextTextPassword.text.toString()
            val confirmPassword = binding.editTextTextPassword2.text.toString()
            val phone = binding.editTextPhone.text.toString().trim()

            // 🔹 Проверяем все поля перед отправкой на сервер
            if (validateFields(fio, password, confirmPassword, phone)) {
                // ✅ Все проверки пройдены — выполняем регистрацию
                performRegister(fio, phone, password)
            }
            // ❌ Если проверка не прошла — ошибки уже показаны в полях, ждём исправления
        }

        // 🔹 Кнопка "Войти" — переход на экран входа для существующих пользователей
        binding.button2.setOnClickListener {
            // ✅ Создаём Intent (намерение) для перехода на другой экран
            startActivity(Intent(this, Entry::class.java))
            // ✅ Закрываем текущий экран, чтобы нельзя было вернуться назад кнопкой "Назад"
            finish()
        }
    }

    /**
     * ✅ ПРОВЕРКА ВВЕДЁННЫХ ПОЛЬЗОВАТЕЛЕМ ДАННЫХ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Проверяет, что ФИО не пустое и содержит минимум 2 символа
     * - Проверяет, что пароль содержит минимум 6 символов
     * - Проверяет, что пароль и подтверждение пароля совпадают
     * - Проверяет, что номер телефона в правильном российском формате
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы не отправлять на сервер заведомо некорректные данные
     * - Чтобы пользователь сразу видел, какие поля нужно исправить
     * - Чтобы предотвратить ошибки на стороне сервера из-за плохих данных
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Поле подсвечивается красным с подсказкой (error text)
     * - Фокус возвращается на проблемное поле (requestFocus)
     * - Функция возвращает false — регистрация не начинается
     *
     * @param fio ФИО пользователя
     * @param password Пароль
     * @param confirmPassword Подтверждение пароля
     * @param phone Номер телефона
     * @return true если все поля валидны, false если есть ошибки
     */
    private fun validateFields(
        fio: String,
        password: String,
        confirmPassword: String,
        phone: String
    ): Boolean {
        // 🔹 Проверка ФИО: минимум 2 символа (имя и фамилия)
        if (fio.length < 2) {
            // ✅ Показываем ошибку прямо в поле ввода
            binding.editTextText.error = "Введите ФИО"
            // ✅ Возвращаем фокус на поле, чтобы пользователь сразу начал исправлять
            binding.editTextText.requestFocus()
            return false
        }

        // 🔹 Проверка пароля: минимум 6 символов для безопасности
        if (password.length < 6) {
            binding.editTextTextPassword.error = "Минимум 6 символов"
            binding.editTextTextPassword.requestFocus()
            return false
        }

        // 🔹 Проверка совпадения паролей: чтобы пользователь не ошибся при вводе
        if (password != confirmPassword) {
            binding.editTextTextPassword2.error = "Пароли не совпадают"
            binding.editTextTextPassword2.requestFocus()
            return false
        }

        // 🔹 Проверка формата телефона: используем PhoneFormatter для надёжности
        // PhoneFormatter принимает: +7..., 8..., 7..., с пробелами и без
        if (!PhoneFormatter.isValidRussianPhone(phone)) {
            binding.editTextPhone.error = "Формат: +79991234567 или 89991234567"
            binding.editTextPhone.requestFocus()
            return false
        }

        // ✅ Все проверки пройдены — данные валидны
        return true
    }

    /**
     * 📤 ОТПРАВКА ДАННЫХ РЕГИСТРАЦИИ НА СЕРВЕР
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Нормализует номер телефона к единому формату +7XXXXXXXXXX
     * - Отправляет запрос на сервер с ФИО, телефоном и паролем
     * - При успехе: показывает сообщение и переходит на экран входа
     * - При ошибке: показывает понятное сообщение и разблокирует кнопку
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы создать учётную запись нового пользователя в системе
     * - Чтобы сервер мог выдать токены для последующей авторизации
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Номер уже зарегистрирован → "Такой номер телефона уже используется"
     * - Ошибка сети → "Нет подключения к интернету. Проверьте соединение."
     * - Ошибка сервера → покажем текст ошибки от сервера
     * - Любая другая ошибка → обработаем через ErrorHandler и покажем диалог
     *
     * @param fio ФИО пользователя
     * @param phone Номер телефона (в любом формате)
     * @param password Пароль пользователя
     */
    private fun performRegister(fio: String, phone: String, password: String) {
        // 🔹 Блокируем кнопку, чтобы пользователь не нажал дважды во время запроса
        binding.button.isEnabled = false
        binding.button.text = "Регистрация..."

        // 🔹 Нормализуем номер телефона: 89991234567 → +79991234567
        // Это нужно, чтобы сервер всегда получал номер в едином формате
        val normalizedPhone = PhoneFormatter.normalize(phone)
        println("📱 Регистрация: исходный='$phone', нормализованный='$normalizedPhone'")

        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        // lifecycleScope автоматически отменяет запрос, если экран закрыт
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.register(fio, normalizedPhone, password)

                // ✅ УСПЕХ: сервер создал аккаунт и вернул ответ
                result.onSuccess { response ->
                    println("✅ Регистрация успешна: пользователь=$fio")

                    // 🔹 Показываем сообщение об успехе (если Activity ещё активен)
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@MainActivity,
                            "✅ Регистрация успешна! Теперь вы можете войти.",
                            Toast.LENGTH_LONG
                        ).show()
                    }

                    // 🔹 Переходим на экран входа, чтобы пользователь вошёл в систему
                    val intent = Intent(this@MainActivity, Entry::class.java)
                    // ✅ Можно передать данные, если нужно:
                    // intent.putExtra("user_phone", normalizedPhone)
                    // intent.putExtra("user_fio", fio)

                    startActivity(intent)
                    finish()  // ✅ Закрываем экран регистрации
                }

                // ❌ ОШИБКА: сервер вернул ошибку или проблема с сетью
                result.onFailure { error ->
                    println("❌ Ошибка регистрации: ${error.message}")

                    // 🔹 Получаем понятное сообщение об ошибке через ErrorHandler
                    val errorMessage = ErrorHandler.handleException(error)

                    // 🔹 Показываем ошибку пользователю (если Activity ещё активен)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@MainActivity,
                            title = "Ошибка регистрации",
                            message = errorMessage
                        )
                    }

                    // 🔹 Разблокируем кнопку для повторной попытки
                    binding.button.isEnabled = true
                    binding.button.text = "Зарегистрироваться"
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в performRegister: ${e.message}")
                e.printStackTrace()

                // 🔹 Показываем общее сообщение об ошибке
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@MainActivity,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }

                // 🔹 Разблокируем кнопку
                binding.button.isEnabled = true
                binding.button.text = "Зарегистрироваться"
            }
        }
    }
}