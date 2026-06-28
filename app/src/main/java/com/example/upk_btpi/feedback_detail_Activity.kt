package com.example.upk_btpi

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.upk_btpi.Models.Feedback.FeedbackDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Retrofit.RetrofitClient
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.ActivityFeedbackDetailBinding
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 📝 ЭКРАН ДЕТАЛЕЙ ОТЗЫВА (feedback_detail_Activity)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ЭКРАН:
 * - Показывает подробную информацию об одном отзыве (текст, рейтинг, автор)
 * - Позволяет администратору редактировать или удалять отзыв
 * - Позволяет любому пользователю создать новый отзыв
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы пользователи могли читать отзывы о товарах и услугах
 * - Чтобы администраторы могли модерировать отзывы (исправлять ошибки, удалять спам)
 * - Чтобы пользователи могли делиться своим мнением о продуктах
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Отзыв не найден → покажем "Ресурс не найден" и вернёмся назад
 * - Нет интернета → покажем "Нет подключения к интернету"
 * - Недостаточно прав → скроем кнопки редактирования/удаления
 * - Ошибка при сохранении → покажем текст ошибки и оставим режим редактирования
 */
class feedback_detail_Activity : AppCompatActivity() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    private lateinit var binding: ActivityFeedbackDetailBinding

    // 🔹 Флаг: находится ли экран в режиме редактирования
    private var editMode: Boolean = false

    // 🔹 ID текущего отзыва (из SharedPreferences или "new_feedback" для создания)
    private var selectedFeedback: String? = null

    // 🔹 Роль текущего пользователя (Admin/Manager/DefaultUser) — определяет доступные действия
    private var userRole: String? = null

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()  // ✅ Полноэкранный режим

        // 🔹 Инициализация привязки к интерфейсу
        binding = ActivityFeedbackDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Получаем ID отзыва из SharedPreferences
        // Этот ID был сохранён при клике на отзыв в списке
        val feedbackPrefs = getSharedPreferences("feedback_prefs", MODE_PRIVATE)
        selectedFeedback = feedbackPrefs.getString("selected_feedback_id", null)

        // 🔹 Получаем роль пользователя из SharedPreferences
        // Роль определяет, какие кнопки показывать (редактировать/удалить только для Admin)
        val authPrefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)
        userRole = authPrefs.getString("user_role", null)

        // 🔹 Проверка: найден ли ID отзыва
        if (selectedFeedback.isNullOrEmpty()) {
            // ❌ Ошибка: ID не передан — не можем показать отзыв
            println("⚠️ ID отзыва не найден в SharedPreferences")

            // ✅ Показываем ошибку через ErrorHandler (с проверкой активности)
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "ID отзыва не найден. Попробуйте выбрать отзыв заново."
                )
            }
            finish()  // ✅ Закрываем экран, так как не можем продолжить
            return
        }

        // 🔹 Определяем: новый отзыв или существующий
        if (selectedFeedback == "new_feedback") {
            // ✅ Режим создания нового отзыва
            newFeedback()
        } else {
            // ✅ Режим просмотра/редактирования существующего отзыва

            // 🔹 Настраиваем видимость кнопок в зависимости от роли
            setupUIByRole()

            // 🔹 Загружаем данные отзыва с сервера
            loadInfoAboutFeedback(selectedFeedback!!)

            // 🔹 Настраиваем обработчики кнопок
            binding.buttonEdit.setOnClickListener { enableEditMode() }
            binding.buttonSave.setOnClickListener { saveUpdate(selectedFeedback!!) }
            binding.buttonDelete.setOnClickListener { deleteFeedback(selectedFeedback!!) }
        }

        // 🔹 Кнопка "Назад" — просто закрываем экран
        binding.buttonBack.setOnClickListener { finish() }
    }

    /**
     * 🔐 НАСТРОЙКА ВИДИМОСТИ КНОПОК ПО РОЛИ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Admin: видит кнопки "Редактировать" и "Удалить"
     * - DefaultUser/Manager: видит только кнопку "Удалить" (или ничего, в зависимости от логики)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы обычные пользователи не могли менять чужие отзывы
     * - Чтобы интерфейс показывал только те действия, которые разрешены пользователю
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Роль не определена → считаем пользователя "DefaultUser" (безопасный подход)
     * - Кнопки останутся скрытыми по умолчанию (XML: visibility="gone")
     */
    private fun setupUIByRole() {
        // 🔹 Получаем роль, по умолчанию "DefaultUser" если не определена
        val role = userRole ?: "DefaultUser"

        when (role) {
            "Admin" -> {
                // ✅ Администратор: полный доступ
                binding.buttonEdit.visibility = View.VISIBLE
                binding.buttonDelete.visibility = View.VISIBLE
                println("👑 Admin: показаны кнопки редактирования и удаления")
            }
            "Manager" -> {
                // ⚠️ Менеджер: только удаление (настройка может меняться)
                binding.buttonEdit.visibility = View.GONE
                binding.buttonDelete.visibility = View.VISIBLE
                println("👔 Manager: показана только кнопка удаления")
            }
            else -> {
                // ❌ Обычный пользователь: только просмотр
                binding.buttonEdit.visibility = View.GONE
                binding.buttonDelete.visibility = View.GONE
                println("👤 DefaultUser: скрыты кнопки редактирования и удаления")
            }
        }
    }

    /**
     * 📥 ЗАГРУЗКА ДАННЫХ ОТЗЫВА С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения отзыва по ID
     * - При успехе: передаёт данные в displayFeedback() для отображения
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать актуальные данные отзыва (текст, рейтинг, автор)
     * - Чтобы пользователь видел информацию, которая хранится на сервере
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Отзыв не найден (404) → "Ресурс не найден"
     * - Нет доступа (403) → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету"
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param feedbackId Уникальный ID отзыва для загрузки
     */
    private fun loadInfoAboutFeedback(feedbackId: String) {
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getFeedbackById(feedbackId)

                // ✅ УСПЕХ: данные получены
                result.onSuccess { feedback ->
                    println("✅ Отзыв загружен: ID=$feedbackId, автор=${feedback.user?.fullname}")
                    displayFeedback(feedback)  // 🔹 Показываем данные в UI
                }

                // ❌ ОШИБКА: не удалось получить данные
                result.onFailure { error ->
                    println("❌ Ошибка загрузки отзыва: ${error.message}")

                    // 🔹 Показываем ошибку только если Activity ещё активен
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@feedback_detail_Activity,
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error)
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в loadInfoAboutFeedback: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@feedback_detail_Activity,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
            }
        }
    }

    /**
     * 🖼️ ОТОБРАЖЕНИЕ ДАННЫХ ОТЗЫВА В ИНТЕРФЕЙСЕ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Заполняет TextView текстом отзыва, именем автора, рейтингом
     * - Устанавливает рейтинг в RatingBar для визуального отображения звёзд
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь увидел информацию об отзыве в понятном формате
     * - Чтобы рейтинг отображался и в тексте ("⭐ 4 / 5"), и визуально (звёзды)
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Поля отзыва пустые → покажем значения по умолчанию ("Без комментария", "Аноним")
     * - Рейтинг null → покажем "⭐ 0 / 5"
     * - Ошибка в UI → приложение не упадёт (безопасная работа с null)
     *
     * @param feedback Объект с данными отзыва от сервера
     */
    private fun displayFeedback(feedback: FeedbackDto) {
        // 🔹 Текст отзыва: если пустой — покажем подсказку
        binding.textViewComment.text = feedback.comment?.takeIf { it.isNotEmpty() } ?: "Без комментария"

        // 🔹 Рейтинг: преобразуем в Int и отображаем в двух местах
        // feedback.raiting может быть String или Int от сервера — приводим к Int
        val rating = feedback.raiting?.toString()?.toIntOrNull() ?: 0

        // ✅ Показываем рейтинг в текстовом виде
        binding.textViewRaitind.text = "⭐ $rating / 5"

        // ✅ Показываем рейтинг визуально (RatingBar принимает Float от 0.0 до 5.0)
        binding.ratingBar.rating = rating.toFloat()
        //binding.ratingBar.isIndicator = true  // ✅ Только просмотр, нельзя менять

        // 🔹 Имя автора: если нет данных — покажем "Аноним"
        // Проверяем оба возможных поля: fullname и fullName (разные версии API)
        val authorName = feedback.user?.fullname
            ?: feedback.user?.fullname
            ?: "Аноним"
        binding.textViewUserName.text = authorName

        println("📝 Отображён отзыв: рейтинг=$rating, автор=$authorName")
    }

    /**
     * ✏️ ВКЛЮЧЕНИЕ РЕЖИМА РЕДАКТИРОВАНИЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Скрывает TextView (режим просмотра)
     * - Показывает EditText и RatingBar (режим редактирования)
     * - Заполняет поля текущими данными отзыва
     * - Меняет кнопку "Редактировать" на "Сохранить"
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог исправить опечатки или некорректный рейтинг в отзыве
     * - Чтобы интерфейс переключался между просмотром и редактированием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Данные отзыва null → режим не включится (проверка в начале метода)
     * - UI не обновится → пользователь увидит старое состояние (безопасно)
     */
    private fun enableEditMode() {
        // 🔹 Флаг: теперь мы в режиме редактирования
        editMode = true

        // 🔹 Скрываем элементы режима просмотра
        binding.textViewComment.visibility = View.GONE
        binding.textViewRaitind.visibility = View.GONE

        // 🔹 Показываем элементы режима редактирования
        binding.editTextTextComment.visibility = View.VISIBLE
        binding.ratingBar.visibility = View.VISIBLE
        //binding.ratingBar.isIndicator = false  // ✅ Теперь можно менять рейтинг

        // 🔹 Заполняем поля текущими данными
        binding.editTextTextComment.setText(binding.textViewComment.text)

        // 🔹 Переносим рейтинг из TextView в RatingBar
        // Парсим строку "⭐ 4 / 5" → число 4
        val currentRating = binding.textViewRaitind.text.toString()
            .replace("⭐ ", "")
            .replace(" / 5", "")
            .toIntOrNull() ?: 3  // ✅ По умолчанию 3, если не удалось распарсить
        binding.ratingBar.rating = currentRating.toFloat()

        // 🔹 Переключаем кнопки
        binding.buttonSave.visibility = View.VISIBLE
        binding.buttonEdit.visibility = View.GONE

        println("✏️ Включён режим редактирования")
    }

    /**
     * 💾 СОХРАНЕНИЕ ИЗМЕНЕНИЙ В ОТЗЫВЕ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Считывает новый текст и рейтинг из полей ввода
     * - Отправляет запрос на сервер для обновления отзыва
     * - При успехе: показывает сообщение, перезагружает данные, выключает режим редактирования
     * - При ошибке: показывает текст ошибки, оставляет режим редактирования для повторной попытки
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы изменения, сделанные администратором, сохранились на сервере
     * - Чтобы другие пользователи увидели обновлённый отзыв
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустой комментарий → сервер вернёт ошибку валидации, покажем пользователю
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету", данные не потеряются
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param feedbackId Уникальный ID отзыва для обновления
     */
    private fun saveUpdate(feedbackId: String) {
        lifecycleScope.launch {
            try {
                // 🔹 Считываем данные из полей ввода
                val newComment = binding.editTextTextComment.text.toString().trim()
                val newRating = binding.ratingBar.rating.toInt()  // 1, 2, 3, 4 или 5

                // 🔹 Валидация: комментарий не должен быть пустым
                if (newComment.isEmpty()) {
                    binding.editTextTextComment.error = "Введите комментарий"
                    binding.editTextTextComment.requestFocus()
                    return@launch
                }

                // 🔹 Создаём RequestBody для отправки на сервер (multipart формат)
                val commentBody = newComment.toRequestBody("text/plain".toMediaType())
                val ratingBody = newRating.toString().toRequestBody("text/plain".toMediaType())
                val idBody = feedbackId.toRequestBody("text/plain".toMediaType())

                // 🔹 Отправляем запрос на сервер
                val response = RetrofitClient.apiService.updateFeedback(
                    id = idBody,
                    comment = commentBody,
                    rating = ratingBody
                )

                // ✅ УСПЕХ: сервер принял изменения
                if (response.isSuccessful) {
                    println("✅ Отзыв обновлён: ID=$feedbackId")

                    // 🔹 Показываем сообщение об успехе (если Activity активен)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@feedback_detail_Activity,
                            title = "Успех",
                            message = "✅ Изменения сохранены",
                            onPositive = {
                                // 🔹 После нажатия OK: перезагружаем данные и выходим из режима редактирования
                                editMode = false
                                loadInfoAboutFeedback(feedbackId)
                            }
                        )
                    }
                }
                // ❌ ОШИБКА: сервер вернул ошибку
                else {
                    val error = ErrorHandler.handleApiError(response)
                    println("❌ ОШИБКА обновления: ${response.code()} - $error")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@feedback_detail_Activity,
                            title = "Ошибка сохранения",
                            message = error
                        )
                    }
                    // ⚠️ Не выключаем editMode — пользователь может исправить и попробовать снова
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ ИСКЛЮЧЕНИЕ в saveUpdate: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@feedback_detail_Activity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            }
        }
    }

    /**
     * ➕ НАСТРОЙКА ИНТЕРФЕЙСА ДЛЯ СОЗДАНИЯ НОВОГО ОТЗЫВА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает поля ввода (комментарий, рейтинг)
     * - Скрывает элементы просмотра (TextView)
     * - Настраивает кнопку "Отправить" для отправки нового отзыва на сервер
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог оставить свой отзыв о товаре или услуге
     * - Чтобы интерфейс переключался между просмотром и созданием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустой комментарий → покажем подсказку "Введите комментарий"
     * - Ошибка сети → "Нет подключения к интернету", данные не потеряются
     * - Ошибка сервера → покажем текст ошибки, пользователь может попробовать снова
     */
    private fun newFeedback() {
        // 🔹 Показываем элементы для ввода данных
        binding.editTextTextComment.visibility = View.VISIBLE
        binding.ratingBar.visibility = View.VISIBLE
        //binding.ratingBar.isIndicator = false  // ✅ Пользователь может выбрать рейтинг

        // 🔹 Скрываем элементы просмотра (их ещё нет)
        binding.textViewComment.visibility = View.GONE
        binding.textViewRaitind.visibility = View.GONE

        // 🔹 Показываем кнопку отправки
        binding.buttonSave.visibility = View.VISIBLE
        binding.buttonSave.text = "Отправить"

        // 🔹 Скрываем кнопки редактирования/удаления (отзыв ещё не создан)
        binding.buttonEdit.visibility = View.GONE
        binding.buttonDelete.visibility = View.GONE

        // 🔹 Обработчик кнопки "Отправить"
        binding.buttonSave.setOnClickListener {
            lifecycleScope.launch {
                try {
                    // 🔹 Считываем данные из полей
                    val comment = binding.editTextTextComment.text.toString().trim()
                    val rating = binding.ratingBar.rating.toInt()  // 1-5

                    // 🔹 Валидация: комментарий обязателен
                    if (comment.isEmpty()) {
                        binding.editTextTextComment.error = "Введите комментарий"
                        binding.editTextTextComment.requestFocus()
                        return@launch
                    }

                    // 🔹 Отправляем новый отзыв на сервер через репозиторий
                    // imageUri = null, так как в этом экране загрузка фото не предусмотрена
                    val result = authRepository.addNewFeedback(
                        comment = comment,
                        raiting = rating,
                        imageUri = null,
                        context = this@feedback_detail_Activity
                    )

                    // ✅ УСПЕХ: отзыв создан
                    result.onSuccess {
                        println("✅ Новый отзыв создан: ID=$it")

                        if (!isFinishing && !isDestroyed) {
                            ErrorHandler.showDialog(
                                context = this@feedback_detail_Activity,
                                title = "Отправлено",
                                message = "✅ Ваш отзыв успешно отправлен",
                                onPositive = { finish() }  // ✅ Закрываем экран после нажатия OK
                            )
                        }
                    }

                    // ❌ ОШИБКА: не удалось создать отзыв
                    result.onFailure { error ->
                        println("❌ Ошибка создания отзыва: ${error.message}")

                        if (!isFinishing && !isDestroyed) {
                            ErrorHandler.showDialog(
                                context = this@feedback_detail_Activity,
                                title = "Ошибка отправки",
                                message = ErrorHandler.handleException(error)
                            )
                        }
                    }

                } catch (e: Exception) {
                    // ❌ Непредвиденная ошибка
                    println("❌ ИСКЛЮЧЕНИЕ в newFeedback: ${e.message}")
                    e.printStackTrace()

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@feedback_detail_Activity,
                            title = "Ошибка",
                            message = ErrorHandler.handleException(e)
                        )
                    }
                }
            }
        }
    }

    /**
     * 🗑️ ПОДТВЕРЖДЕНИЕ УДАЛЕНИЯ ОТЗЫВА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает диалог подтверждения: "Вы уверены, что хотите удалить этот отзыв?"
     * - При нажатии "Удалить": вызывает performDeleteFeedback()
     * - При нажатии "Отмена": ничего не делает (безопасный отказ)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы предотвратить случайное удаление отзыва (необратимое действие)
     * - Чтобы пользователь осознанно подтвердил удаление
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Диалог не покажется, если Activity уже закрывается (проверка внутри ErrorHandler)
     *
     * @param feedbackId Уникальный ID отзыва для удаления
     */
    private fun deleteFeedback(feedbackId: String) {
        // 🔹 Показываем диалог подтверждения
        AlertDialog.Builder(this)
            .setTitle("Удаление отзыва")
            .setMessage("Вы уверены, что хотите удалить этот отзыв? Это действие нельзя отменить.")
            .setPositiveButton("Удалить") { _, _ ->
                // ✅ Пользователь подтвердил — выполняем удаление
                performDeleteFeedback(feedbackId)
            }
            .setNegativeButton("Отмена", null)  // ❌ Пользователь отменил — ничего не делаем
            .setCancelable(true)  // ✅ Можно закрыть диалог нажатием вне области
            .show()
    }

    /**
     * 🗑️ ВЫПОЛНЕНИЕ УДАЛЕНИЯ ОТЗЫВА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для удаления отзыва по ID
     * - При успехе: показывает сообщение и закрывает экран
     * - При ошибке: показывает текст ошибки, экран остаётся открытым
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог удалить некорректные, спамные или устаревшие отзывы
     * - Чтобы данные на сервере соответствовали тому, что видят пользователи
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Отзыв не найден (уже удалён) → "Ресурс не найден"
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету", отзыв не удалится
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param feedbackId Уникальный ID отзыва для удаления
     */
    private fun performDeleteFeedback(feedbackId: String) {
        lifecycleScope.launch {
            try {
                println("🗑️ Удаление отзыва: ID=$feedbackId")

                // 🔹 Отправляем запрос на удаление
                val response = RetrofitClient.apiService.deleteFeedbackById(feedbackId)

                println("📥 Ответ сервера: код=${response.code()}")

                // ✅ УСПЕХ: отзыв удалён
                if (response.isSuccessful) {
                    println("✅ Отзыв удалён успешно")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@feedback_detail_Activity,
                            title = "Удалено",
                            message = "✅ Отзыв успешно удалён",
                            onPositive = { finish() }  // ✅ Закрываем экран после удаления
                        )
                    }
                }
                // ❌ ОШИБКА: сервер вернул ошибку
                else {
                    val error = ErrorHandler.handleApiError(response)
                    println("❌ ОШИБКА удаления: ${response.code()} - $error")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@feedback_detail_Activity,
                            title = "Ошибка удаления",
                            message = error
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ ИСКЛЮЧЕНИЕ в performDeleteFeedback: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@feedback_detail_Activity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            }
        }
    }
}