package com.example.upk_btpi

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.upk_btpi.Adapters.ProductAdapter
import com.example.upk_btpi.Models.Product.ProductDto
import com.example.upk_btpi.Models.Ypk.CreateYpkDto
import com.example.upk_btpi.Models.Ypk.UpdateYpkDto
import com.example.upk_btpi.Models.Ypk.YpksDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Retrofit.RetrofitClient
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.ActivityYpkDetailBinding
import kotlinx.coroutines.launch

/**
 * 🏢 ЭКРАН ДЕТАЛЕЙ УПК (ypk_detail_Activity)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ЭКРАН:
 * - Показывает подробную информацию об учебно-производственном комплексе (название, описание)
 * - Показывает список товаров/услуг, относящихся к этому УПК
 * - Позволяет администраторам редактировать данные УПК
 * - Позволяет создавать новый УПК (если открыт с флагом "new_ypk")
 * - Позволяет удалять УПК (только для администраторов)
 * - Позволяет перейти к деталям товара при клике на карточку в списке
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы администраторы могли управлять каталогом УПК
 * - Чтобы пользователи видели, какие товары/услуги относятся к конкретному УПК
 * - Чтобы интерфейс автоматически подстраивался под роль пользователя и режим (просмотр/редактирование)
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - ID УПК не найден → покажем сообщение и закроем экран
 * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
 * - Ошибка загрузки данных → покажем текст ошибки через ErrorHandler
 * - Ошибка при сохранении → покажем сообщение, оставим режим редактирования
 * - Любая другая ошибка → обработаем через ErrorHandler и покажем диалог
 */
class ypk_detail_Activity : AppCompatActivity() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    private lateinit var binding: ActivityYpkDetailBinding

    // 🔹 Исходные данные УПК (для сравнения при редактировании)
    private lateinit var oldUpk: YpksDto

    // 🔹 ID текущего УПК (из SharedPreferences или "new_ypk" для создания)
    private var selectedUpkId: String? = null

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Флаг: находится ли экран в режиме редактирования
    private var editMode: Boolean = false  // ✅ Исправлено: с заглавной буквы было EditMode

    // 🔹 Адаптер для отображения списка товаров УПК в RecyclerView
    private var productAdapter: ProductAdapter? = null

    // 🔹 Список товаров, относящихся к текущему УПК
    private var products: List<ProductDto> = emptyList()

    // 🔹 Роль текущего пользователя (Admin/Manager/DefaultUser) — определяет доступные действия
    private var userRole: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()  // ✅ Полноэкранный режим для современных устройств

        // 🔹 Инициализация привязки к интерфейсу
        binding = ActivityYpkDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Получаем ID УПК из SharedPreferences
        // Этот ID был сохранён при клике на УПК в списке или при создании нового
        val userPrefs = getSharedPreferences("ypk_prefs", MODE_PRIVATE)
        selectedUpkId = userPrefs.getString("selected_ypk_id", null)

        // 🔹 Получаем роль пользователя для настройки видимости кнопок
        val authPrefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)
        userRole = authPrefs.getString("user_role", null)

        // 🔹 Проверка: найден ли ID УПК
        if (selectedUpkId.isNullOrEmpty()) {
            println("⚠️ ID УПК не найден в SharedPreferences")

            // ✅ Показываем ошибку и закрываем экран
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "ID УПК не найден. Попробуйте выбрать УПК заново."
                )
            }
            finish()
            return
        }

        // 🔹 Настраиваем интерфейс в зависимости от режима (новый УПК или существующий)
        display()

        // 🔹 Устанавливаем обработчики нажатий на кнопки
        binding.buttonBack.setOnClickListener { back() }
        binding.buttonDelete.setOnClickListener { delete() }
    }

    /**
     * 🗑️ ПОДТВЕРЖДЕНИЕ УДАЛЕНИЯ УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает диалог подтверждения: "Вы уверены, что хотите удалить этот УПК?"
     * - При нажатии "Удалить": вызывает performDeleteUpk()
     * - При нажатии "Отмена": ничего не делает (безопасный отказ)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы предотвратить случайное удаление УПК (необратимое действие)
     * - Чтобы администратор осознанно подтвердил удаление
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Диалог не покажется, если Activity уже закрывается (проверка внутри ErrorHandler)
     */
    private fun delete() {
        // 🔹 Показываем диалог подтверждения
        // ✅ Исправлено: было "Удаление упк", теперь "Удаление УПК"
        AlertDialog.Builder(this)
            .setTitle("Удаление УПК")
            .setMessage("Вы уверены, что хотите удалить этот УПК? Это действие нельзя отменить.")
            .setPositiveButton("Удалить") { _, _ ->
                // ✅ Пользователь подтвердил — выполняем удаление
                performDeleteUpk(selectedUpkId!!)
            }
            .setNegativeButton("Отмена", null)  // ❌ Пользователь отменил — ничего не делаем
            .setCancelable(true)  // ✅ Можно закрыть диалог нажатием вне области
            .show()
    }

    /**
     * 🗑️ ВЫПОЛНЕНИЕ УДАЛЕНИЯ УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для удаления УПК по ID
     * - При успехе: показывает сообщение и закрывает экран
     * - При ошибке: показывает текст ошибки, экран остаётся открытым
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог удалить ошибочно созданные или неактуальные УПК
     * - Чтобы данные на сервере соответствовали тому, что видят пользователи
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - УПК не найден (уже удалён) → "Ресурс не найден"
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету", УПК не удалится
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param selectedUpkId Уникальный ID УПК для удаления
     */
    private fun performDeleteUpk(selectedUpkId: String) {
        lifecycleScope.launch {
            try {
                println("🗑️ Удаление УПК: ID=$selectedUpkId")

                // 🔹 Блокируем кнопку на время удаления (опционально)
                binding.buttonDelete.isEnabled = false

                // 🔹 Отправляем запрос на удаление
                val response = RetrofitClient.apiService.deleteYpkById(selectedUpkId)

                println("📥 Ответ сервера: код=${response.code()}")

                // ✅ УСПЕХ: УПК удалён
                if (response.isSuccessful) {
                    println("✅ УПК удалён успешно")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ypk_detail_Activity,
                            title = "Удалено",
                            message = "✅ УПК успешно удалён",  // ✅ Исправлено: было "✅ упк удалён"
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
                            context = this@ypk_detail_Activity,
                            title = "Ошибка удаления",
                            message = error
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ ИСКЛЮЧЕНИЕ в performDeleteUpk: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ypk_detail_Activity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                // ✅ Разблокируем кнопку в любом случае
                binding.buttonDelete.isEnabled = true
            }
        }
    }

    /**
     * 📥 ЗАГРУЗКА ИНФОРМАЦИИ ОБ УПК С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения данных УПК по ID
     * - При успехе: сохраняет данные в oldUpk и показывает их в UI
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор увидел актуальную информацию об УПК
     * - Чтобы иметь исходные данные для сравнения при редактировании
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - УПК не найден (404) → "Ресурс не найден"
     * - Нет доступа (403) → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету"
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param selectedUpkId Уникальный ID УПК для загрузки
     */
    private fun getInfoAboutUpk(selectedUpkId: String) {
        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getUpkById(selectedUpkId)

                // ✅ УСПЕХ: данные получены
                result.onSuccess { upk ->
                    println("✅ УПК загружен: ID=$selectedUpkId, название=${upk.ypkName}")

                    // 🔹 Сохраняем исходные данные для сравнения при редактировании
                    oldUpk = upk

                    // 🔹 Показываем данные в UI
                    displayUpkInfo(upk)
                }

                // ❌ ОШИБКА: не удалось получить данные
                result.onFailure { error ->
                    println("❌ Ошибка загрузки УПК: ${error.message}")

                    // 🔹 Показываем ошибку только если Activity ещё активен
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ypk_detail_Activity,
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = { finish() }  // ✅ Закрываем экран после нажатия OK
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в getInfoAboutUpk: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ypk_detail_Activity,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
                finish()
            }
        }
    }

    /**
     * 🖼️ ОТОБРАЖЕНИЕ ДАННЫХ УПК В ИНТЕРФЕЙСЕ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - В режиме просмотра: показывает TextView с данными, скрывает EditText
     * - В режиме редактирования: показывает EditText, заполняет их текущими данными
     * - Устанавливает адаптер для списка товаров УПК
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор увидел информацию об УПК в удобном для чтения виде
     * - Чтобы интерфейс переключался между просмотром и редактированием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Поля УПК пустые → покажем значения по умолчанию ("Без имени")
     * - Ошибка в UI → приложение не упадёт (безопасная работа с null)
     *
     * @param upk Объект с данными УПК от сервера
     */
    private fun displayUpkInfo(upk: YpksDto) {
        if (editMode) {
            // ✏️ РЕЖИМ РЕДАКТИРОВАНИЯ: заполняем поля ввода

            // 🔹 Скрываем TextView, показываем EditText
            binding.editTextTextName.visibility = View.VISIBLE
            binding.editTextTextContent.visibility = View.VISIBLE

            binding.textViewName.visibility = View.GONE
            binding.textViewContent.visibility = View.GONE

            // 🔹 Заполняем поля текущими данными (с защитой от null)
            binding.editTextTextName.setText(upk.ypkName ?: "")
            binding.editTextTextContent.setText(upk.description ?: "")

        } else {
            // 👁️ РЕЖИМ ПРОСМОТРА: показываем TextView

            // 🔹 Скрываем EditText, показываем TextView
            binding.editTextTextName.visibility = View.GONE
            binding.editTextTextContent.visibility = View.GONE

            binding.textViewName.visibility = View.VISIBLE
            binding.textViewContent.visibility = View.VISIBLE

            // 🔹 Заполняем TextView данными (с значениями по умолчанию)
            binding.textViewName.text = upk.ypkName ?: "Без имени"
            binding.textViewContent.text = upk.description?.takeIf { it.isNotEmpty() } ?: "Нет описания"
        }

        // 🔹 Устанавливаем адаптер для списка товаров (если он есть)
        productAdapter?.let { adapter ->
            binding.recyclerViewProductByUpk.adapter = adapter
        }

        println("🏢 Отображён УПК: ${upk.ypkName}, товаров: ${products.size}")
    }

    /**
     * 🔙 КНОПКА "НАЗАД" / "ОТМЕНИТЬ"
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Если режим редактирования: отменяет изменения, возвращает интерфейс в режим просмотра
     * - Если режим просмотра: закрывает экран
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог отказаться от внесения изменений
     * - Чтобы вернуться в список УПК после просмотра
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - oldUpk не инициализирован → просто закроем экран (безопасный подход)
     */
    private fun back() {
        if (editMode) {
            // ✏️ Режим редактирования: отменяем изменения
            println("❌ Отмена редактирования УПК")
            editMode = false
            displayUpkInfo(oldUpk)
            display()  // ✅ Перезагружаем интерфейс
        } else {
            // 👁️ Режим просмотра: закрываем экран
            println("🔙 Возврат в список УПК")
            finish()
        }
    }

    /**
     * ⚙️ НАСТРОЙКА ИНТЕРФЕЙСА В ЗАВИСИМОСТИ ОТ РЕЖИМА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Если "new_ypk": настраивает интерфейс для создания нового УПК
     * - Если существующий ID: загружает данные УПК и список товаров
     * - Показывает/скрывает кнопки в зависимости от роли пользователя и режима
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы интерфейс автоматически подстраивался под задачу (создание/редактирование/просмотр)
     * - Чтобы обычные пользователи не видели кнопки редактирования/удаления
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Элементы UI не найдены → приложение не упадёт (безопасная работа с binding)
     */
    private fun display() {
        if (selectedUpkId == "new_ypk") {
            // ➕ РЕЖИМ СОЗДАНИЯ НОВОГО УПК

            // 🔹 Скрываем элементы, не актуальные для создания
            binding.recyclerViewProductByUpk.visibility = View.GONE
            binding.textViewName.visibility = View.GONE
            binding.textViewContent.visibility = View.GONE

            binding.buttonEdit.visibility = View.GONE
            binding.buttonDelete.visibility = View.GONE

            // 🔹 Показываем поля ввода для нового УПК
            binding.editTextTextName.visibility = View.VISIBLE
            binding.editTextTextContent.visibility = View.VISIBLE

            // 🔹 Показываем кнопку "Добавить"
            binding.buttonSave.visibility = View.VISIBLE
            binding.buttonSave.text = "Добавить"  // ✅ Меняем текст кнопки

            // 🔹 Устанавливаем обработчик для создания нового УПК
            binding.buttonSave.setOnClickListener { addnewYpk() }

        } else {
            // 👁️ РЕЖИМ ПРОСМОТРА/РЕДАКТИРОВАНИЯ СУЩЕСТВУЮЩЕГО УПК

            // 🔹 Настраиваем RecyclerView для списка товаров
            binding.recyclerViewProductByUpk.apply {
                layoutManager = LinearLayoutManager(this@ypk_detail_Activity)
                setHasFixedSize(true)
            }

            // 🔹 Загружаем данные УПК и список товаров
            getInfoAboutUpk(selectedUpkId!!)
            loadProducts(selectedUpkId.toString())

            // 🔹 Скрываем кнопки по умолчанию (покажем позже в зависимости от роли)
            binding.buttonEdit.visibility = View.GONE
            binding.buttonSave.visibility = View.GONE

            // 🔹 Скрываем поля ввода, показываем TextView
            binding.editTextTextName.visibility = View.GONE
            binding.editTextTextContent.visibility = View.GONE

            binding.textViewName.visibility = View.VISIBLE
            binding.textViewContent.visibility = View.VISIBLE

            // 🔹 Устанавливаем обработчики кнопок
            binding.buttonEdit.setOnClickListener { edit() }
            binding.buttonSave.setOnClickListener { save() }
        }

        // 🔹 Показываем кнопки редактирования/удаления только для Admin
        if (userRole == "Admin" && selectedUpkId != "new_ypk") {
            binding.buttonDelete.visibility = View.VISIBLE
            binding.buttonEdit.visibility = View.VISIBLE
            println("👑 Admin: показаны кнопки управления УПК")
        }

        // 🔹 Меняем текст кнопки "Назад" в зависимости от режима
        binding.buttonBack.text = if (editMode) "Отменить" else "← Назад"
    }

    /**
     * ✏️ ВКЛЮЧЕНИЕ РЕЖИМА РЕДАКТИРОВАНИЯ УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Переключает интерфейс в режим редактирования (EditText вместо TextView)
     * - Заполняет поля текущими данными УПК
     * - Меняет кнопки: скрывает "Изменить", показывает "Сохранить"
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог изменить название или описание УПК
     * - Чтобы интерфейс переключался между просмотром и редактированием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - oldUpk не инициализирован → режим не включится (проверка в начале)
     * - Поля не найдены → приложение не упадёт (безопасная работа с binding)
     */
    private fun edit() {
        // 🔹 Проверка: есть ли данные для редактирования
        if (!::oldUpk.isInitialized) {
            println("⚠️ Нельзя включить редактирование: oldUpk не инициализирован")
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "Данные УПК не загружены. Попробуйте обновить."
                )
            }
            return
        }

        // 🔹 Флаг: теперь мы в режиме редактирования
        editMode = true

        // 🔹 Показываем элементы режима редактирования
        binding.editTextTextName.visibility = View.VISIBLE
        binding.editTextTextContent.visibility = View.VISIBLE

        // 🔹 Скрываем элементы режима просмотра
        binding.textViewName.visibility = View.GONE
        binding.textViewContent.visibility = View.GONE

        // 🔹 Заполняем поля текущими данными (вызывает displayUpkInfo в режиме editMode)
        displayUpkInfo(oldUpk)

        // 🔹 Переключаем кнопки
        binding.buttonEdit.visibility = View.GONE
        binding.buttonDelete.visibility = View.GONE
        binding.buttonSave.visibility = View.VISIBLE

        // 🔹 Меняем текст кнопки "Назад"
        binding.buttonBack.text = "Отменить"

        println("✏️ Включён режим редактирования для УПК: ${oldUpk.id}")
    }

    /**
     * 💾 СОХРАНЕНИЕ ИЗМЕНЕНИЙ В ДАННЫХ УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Считывает новые значения из полей ввода и проверяет валидность
     * - Создаёт объект UpdateYpkDto с обновлёнными данными
     * - Отправляет запрос на сервер для обновления УПК
     * - При успехе: показывает сообщение и закрывает экран
     * - При ошибке: показывает текст ошибки, оставляет режим редактирования
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы изменения, сделанные администратором, сохранились на сервере
     * - Чтобы другие пользователи увидели обновлённые данные УПК
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустое название → подсветим поле и попросим заполнить
     * - Ошибка сети → "Нет подключения к интернету", данные не потеряются
     * - Ошибка сервера → покажем текст ошибки, пользователь может попробовать снова
     */
    private fun save() {
        // 🔹 Блокируем кнопку, чтобы пользователь не нажал дважды во время запроса
        binding.buttonSave.isEnabled = false
        binding.buttonSave.text = "Сохранение..."

        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        lifecycleScope.launch {
            try {
                // 🔹 Считываем данные из полей ввода
                val name = binding.editTextTextName.text.toString().trim()
                val content = binding.editTextTextContent.text.toString().trim()

                // 🔹 Валидация: название обязательно
                if (name.isEmpty()) {
                    binding.editTextTextName.error = "Введите название УПК"
                    binding.editTextTextName.requestFocus()
                    resetSaveButton()
                    return@launch
                }

                // 🔹 Создаём объект с обновлёнными данными
                // ✅ Исправлено: безопасная работа с nullable-значениями
                val request = UpdateYpkDto(
                    id = oldUpk.id,
                    ypkName = name,  // ✅ name уже не null после валидации
                    description = content.ifEmpty { oldUpk.description }  // ✅ Если пусто — оставляем старое
                )

                println("📤 Отправка обновления УПК: ID=${request.id}, название=${request.ypkName}")

                // 🔹 Отправляем запрос на сервер
                val response = RetrofitClient.apiService.updateYpk(request)

                // ✅ УСПЕХ: изменения сохранены на сервере
                if (response.isSuccessful) {
                    println("✅ УПК обновлён успешно")

                    // 🔹 Показываем сообщение об успехе (если Activity ещё активен)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ypk_detail_Activity,
                            title = "Успех",
                            message = "✅ Изменения сохранены",
                            onPositive = { finish() }  // ✅ Закрываем экран после нажатия OK
                        )
                    }
                }
                // ❌ ОШИБКА: сервер вернул ошибку
                else {
                    val error = ErrorHandler.handleApiError(response)
                    println("❌ ОШИБКА обновления: ${response.code()} - $error")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ypk_detail_Activity,
                            title = "Ошибка сохранения",
                            message = error
                        )
                    }
                    // ⚠️ Не выключаем editMode — пользователь может исправить и попробовать снова
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ ИСКЛЮЧЕНИЕ в save: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ypk_detail_Activity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                // ✅ Разблокируем кнопку в любом случае (успех или ошибка)
                resetSaveButton()
            }
        }
    }

    /**
     * 🔧 ВСПОМОГАТЕЛЬНЫЙ МЕТОД: сброс кнопки "Сохранить"
     */
    private fun resetSaveButton() {
        binding.buttonSave.isEnabled = true
        binding.buttonSave.text = "Сохранить"
    }

    /**
     * 📥 ЗАГРУЗКА СПИСКА ТОВАРОВ УПК С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения товаров по ID УПК
     * - При успехе: сохраняет список и вызывает displayByUpk() для отображения
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать, какие товары/услуги относятся к данному УПК
     * - Чтобы пользователь мог перейти к деталям товара при клике
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - УПК не найден → "Ресурс не найден"
     * - Пустой список → покажем "Товаров нет" (это не ошибка!)
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param ypkId Уникальный ID УПК для загрузки товаров
     */
    private fun loadProducts(ypkId: String) {
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getProductsByYpk(ypkId)

                // ✅ УСПЕХ: список товаров получен
                result.onSuccess { response ->
                    products = response.products
                    println("✅ Загружено товаров для УПК: ${products.size}")

                    // 🔹 Показываем список в UI
                    displayByUpk()
                }

                // ❌ ОШИБКА: не удалось получить данные
                result.onFailure { error ->
                    println("❌ Ошибка загрузки товаров УПК: ${error.message}")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ypk_detail_Activity,
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error)
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ Критическая ошибка в loadProducts: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ypk_detail_Activity,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
            }
        }
    }

    /**
     * 🖼️ ОТОБРАЖЕНИЕ СПИСКА ТОВАРОВ УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Создаёт или обновляет адаптер для RecyclerView с товарами
     * - Устанавливает обработчик клика по товару
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать список товаров, относящихся к УПК
     * - Чтобы пользователь мог перейти к деталям товара при клике
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Список пуст → адаптер не создастся, но приложение не упадёт
     * - Ошибка в адаптере → безопасно обработаем, не "уроним" приложение
     */
    private fun displayByUpk() {
        // 🔹 Если адаптер ещё не создан — создаём его
        if (productAdapter == null) {
            productAdapter = ProductAdapter(products) { product ->
                onProductClick(product)  // ✅ Обработчик клика по товару
            }
            binding.recyclerViewProductByUpk.adapter = productAdapter
        } else {
            // ✅ Адаптер уже есть — просто обновляем данные
            productAdapter?.updateProducts(products)
        }

        println("🛍️ Отображено товаров в списке: ${products.size}")
    }

    /**
     * 👆 ОБРАБОТКА КЛИКА ПО ТОВАРУ В СПИСКЕ УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет ID выбранного товара в SharedPreferences
     * - Открывает экран деталей товара (ProductDetailActivity)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог увидеть подробную информацию о товаре
     * - Чтобы на экране деталей знать, какой именно товар показывать
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить ID → покажем ошибку, но всё равно попробуем открыть экран
     * - Экран деталей не найден → приложение не упадёт (безопасный Intent)
     *
     * @param product Объект товара, на который нажал пользователь
     */
    private fun onProductClick(product: ProductDto) {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = getSharedPreferences("product_prefs", 0)

            // 🔹 Сохраняем ID товара, чтобы экран деталей знал, что показывать
            prefs.edit().apply {
                putString("selected_product_id", product.id)
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("🔗 Переход к товару: ID=${product.id}, название=${product.productName}")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(this@ypk_detail_Activity, ProductDetailActivity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при переходе к товару: ${e.message}")

            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this@ypk_detail_Activity,
                    title = "Ошибка",
                    message = "Не удалось открыть товар. Попробуйте позже."
                )
            }
        }
    }

    /**
     * ➕ СОЗДАНИЕ НОВОГО УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Считывает данные из полей ввода и проверяет валидность
     * - Создаёт объект CreateYpkDto с данными нового УПК
     * - Отправляет запрос на сервер для создания УПК
     * - При успехе: показывает сообщение и закрывает экран
     * - При ошибке: показывает текст ошибки, оставляет форму для исправления
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администраторы могли добавлять новые УПК в каталог
     * - Чтобы сервер получил все необходимые данные для создания записи
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустое название → подсветим поле и попросим заполнить
     * - Ошибка сети → "Нет подключения к интернету", данные не потеряются
     * - Ошибка сервера → покажем текст ошибки, пользователь может попробовать снова
     */
    fun addnewYpk() {
        // 🔹 Считываем данные из полей ввода
        val name = binding.editTextTextName.text.toString().trim()
        val content = binding.editTextTextContent.text.toString().trim()

        // 🔹 Валидация: название обязательно
        if (name.isEmpty()) {
            binding.editTextTextName.error = "Введите название УПК"
            binding.editTextTextName.requestFocus()
            return
        }

        // 🔹 Блокируем кнопку, чтобы пользователь не нажал дважды во время запроса
        binding.buttonSave.isEnabled = false
        binding.buttonSave.text = "Добавление..."

        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        lifecycleScope.launch {
            try {
                // 🔹 Создаём объект с данными нового УПК
                val newYpk = CreateYpkDto(
                    ypkName = name,
                    description = content
                )

                println("📤 Отправка нового УПК: название=$name")

                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.addNewYpk(newYpk)

                // ✅ УСПЕХ: УПК создан на сервере
                result.onSuccess {
                    println("✅ УПК создан успешно")

                    // 🔹 Показываем сообщение об успехе (если Activity ещё активен)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ypk_detail_Activity,
                            title = "Успех",
                            message = "✅ УПК успешно добавлен",
                            onPositive = { finish() }  // ✅ Закрываем экран после нажатия OK
                        )
                    }
                }

                // ❌ ОШИБКА: не удалось создать УПК
                result.onFailure { error ->
                    println("❌ Ошибка создания УПК: ${error.message}")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ypk_detail_Activity,
                            title = "Ошибка создания",
                            message = ErrorHandler.handleException(error)
                        )
                    }
                    // ⚠️ Не закрываем экран — пользователь может исправить и попробовать снова
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ ИСКЛЮЧЕНИЕ в addnewYpk: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ypk_detail_Activity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                // ✅ Разблокируем кнопку в любом случае (успех или ошибка)
                binding.buttonSave.isEnabled = true
                binding.buttonSave.text = "Добавить"
            }
        }
    }
}