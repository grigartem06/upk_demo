package com.example.upk_btpi

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.upk_btpi.Models.Order.OrderDto
import com.example.upk_btpi.Models.Order.UpdateOrderDto
import com.example.upk_btpi.Models.StatusOrder.StatusOrderDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Retrofit.RetrofitClient
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.ActivityOrderDetailBinding
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 📋 ЭКРАН ДЕТАЛЕЙ ЗАКАЗА (order_detail_Activity)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ЭКРАН:
 * - Показывает подробную информацию об одном заказе (дата, статус, товар, комментарии)
 * - Позволяет администратору или менеджеру редактировать статус и комментарии заказа
 * - Позволяет удалять заказ (только для администраторов)
 * - Форматирует дату заказа в понятный для пользователя вид
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы сотрудники могли отслеживать и управлять заказами клиентов
 * - Чтобы менять статус заказа (например, "Новый" → "В работе" → "Готов")
 * - Чтобы добавлять комментарии от исполнителя для клиента
 * - Чтобы удалять ошибочно созданные заказы
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Заказ не найден → покажем "Ресурс не найден" и закроем экран
 * - Нет прав на редактирование → скроем кнопки "Изменить" и "Удалить"
 * - Ошибка сети при сохранении → покажем "Нет подключения к интернету"
 * - Ошибка сервера → покажем текст ошибки через ErrorHandler
 * - Любая другая ошибка → обработаем безопасно и покажем диалог
 */
class order_detail_Activity : AppCompatActivity() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    private lateinit var binding: ActivityOrderDetailBinding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Флаг: находится ли экран в режиме редактирования
    private var isEditMode = false

    // 🔹 Роль текущего пользователя (Admin/Manager/DefaultUser) — определяет доступные действия
    private var userRole: String? = null

    // 🔹 ID текущего заказа (из SharedPreferences)
    private lateinit var currentOrderId: String

    // 🔹 Исходные данные заказа (для сравнения при редактировании)
    private lateinit var oldOrder: OrderDto

    // 🔹 Список доступных статусов заказа (для spinner)
    private var statusOrders: List<StatusOrderDto> = emptyList()

    // 🔹 Выбранный ID статуса (из spinner)
    private var selectedStatusId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()  // ✅ Полноэкранный режим для современных устройств

        // 🔹 Инициализация привязки к интерфейсу
        binding = ActivityOrderDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Получаем ID заказа из SharedPreferences
        // Этот ID был сохранён при клике на заказ в списке
        val orderPrefs = getSharedPreferences("order_prefs", 0)
        val authPrefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)

        currentOrderId = orderPrefs.getString("selected_orderId", null).toString()
        userRole = authPrefs.getString("user_role", null)

        // 🔹 Проверка: найден ли ID заказа
        if (currentOrderId.isEmpty() || currentOrderId == "null") {
            println("⚠️ ID заказа не найден в SharedPreferences")

            // ✅ Показываем ошибку и закрываем экран
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "ID заказа не найден. Попробуйте выбрать заказ заново."
                )
            }
            finish()
            return
        }

        // 🔹 Загружаем данные заказа с сервера
        loadOrderDetails(currentOrderId)

        // 🔹 Показываем кнопки редактирования/удаления только для Admin и Manager
        if (userRole != "DefaultUser") {
            binding.editButton.visibility = View.VISIBLE
            binding.buttonDelete.visibility = View.VISIBLE
        }

        // 🔹 Кнопка "Изменить" — включаем режим редактирования
        binding.editButton.setOnClickListener {
            enableEditMode()
        }

        // 🔹 Кнопка "Сохранить" — сохраняем изменения заказа
        binding.ButtonSave.setOnClickListener {
            saveChanges()
        }

        // 🔹 Кнопка "Назад" — просто закрываем экран
        binding.backBtn.setOnClickListener {
            finish()
        }

        // 🔹 Кнопка "Удалить" — показываем диалог подтверждения
        binding.buttonDelete.setOnClickListener {
            deleteOrder()
        }
    }

    /**
     * ✏️ ВКЛЮЧЕНИЕ РЕЖИМА РЕДАКТИРОВАНИЯ ЗАКАЗА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Скрывает TextView (режим просмотра)
     * - Показывает EditText и Spinner (режим редактирования)
     * - Заполняет поля текущими данными заказа
     * - Загружает список статусов для выбора в Spinner
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор/менеджер мог изменить статус заказа
     * - Чтобы добавить или отредактировать комментарий от исполнителя
     * - Чтобы интерфейс переключался между просмотром и редактированием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Данные заказа null → режим не включится (проверка в начале)
     * - Ошибка загрузки статусов → покажем дефолтные значения
     * - UI не обновится → пользователь увидит старое состояние (безопасно)
     */
    private fun enableEditMode() {
        // 🔹 Флаг: теперь мы в режиме редактирования
        isEditMode = true

        // 🔹 Скрываем кнопку "Изменить" (покажем "Сохранить")
        binding.editButton.visibility = View.GONE

        // 🔹 Настройка интерфейса в зависимости от роли пользователя
        when (userRole) {
            "Manager" -> {
                // 👔 Менеджер: может менять только комментарий исполнителя и статус
                binding.textViewCustomersComment.visibility = View.GONE
                binding.editTextCustomersComment.visibility = View.VISIBLE
                binding.editTextCustomersComment.setText(oldOrder.customersComment ?: "")

                // 🔹 Показываем Spinner для выбора статуса
                binding.textViewStatusName.visibility = View.GONE
                binding.spinnerStatusName.visibility = View.VISIBLE
            }
            "Admin" -> {
                // 👑 Администратор: полный доступ ко всем полям
                binding.editButton.visibility = View.VISIBLE  // ✅ Админ может нажать "Изменить" ещё раз

                // 🔹 Комментарий исполнителя (редактируемый)
                binding.textViewCustomersComment.visibility = View.GONE
                binding.editTextCustomersComment.visibility = View.VISIBLE
                binding.editTextCustomersComment.setText(oldOrder.customersComment ?: "")

                // 🔹 Комментарий заказчика (только для админа)
                binding.textViewUserComment.visibility = View.GONE
                binding.editTextUserComment.visibility = View.VISIBLE
                binding.editTextUserComment.setText(oldOrder.userComment ?: "")

                // 🔹 Spinner для выбора статуса
                binding.textViewStatusName.visibility = View.GONE
                binding.spinnerStatusName.visibility = View.VISIBLE
            }
            else -> {
                // ❌ Обычный пользователь: не должен видеть кнопку "Изменить"
                println("⚠️ Попытка редактирования пользователем с ролью: $userRole")
                return
            }
        }

        // 🔹 Загружаем список статусов для Spinner (асинхронно)
        loadSpinner()

        // 🔹 Показываем кнопку "Сохранить"
        binding.ButtonSave.visibility = View.VISIBLE

        println("✏️ Включён режим редактирования для заказа: $currentOrderId")
    }

    /**
     * 📥 ЗАГРУЗКА СПИСКА СТАТУСОВ ДЛЯ SPINNER
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения всех доступных статусов заказа
     * - При успехе: сохраняет список и вызывает setupSpinner() для настройки UI
     * - При ошибке: логирует ошибку и использует дефолтные значения
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог выбрать новый статус для заказа из выпадающего списка
     * - Чтобы статусы загружались динамически с сервера (а не были зашиты в коде)
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - Сервер вернул ошибку → используем дефолтные статусы ("Новый", "В работе", "Готов")
     * - Любая другая ошибка → обработаем через ErrorHandler
     */
    private fun loadSpinner() {
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер
                val response = RetrofitClient.apiService.getAllStatusOrder()

                // ✅ УСПЕХ: сервер вернул список статусов
                if (response.isSuccessful && response.body() != null) {
                    statusOrders = response.body()!!.statusOrders
                    println("✅ Загружено статусов: ${statusOrders.size}")

                    // 🔹 Настраиваем Spinner с полученными данными
                    setupSpinner()
                }
                // ❌ ОШИБКА: сервер вернул ошибку
                else {
                    val error = ErrorHandler.handleApiError(response)
                    println("❌ Ошибка загрузки статусов: ${response.code()} - $error")

                    // 🔹 Используем дефолтные статусы как fallback
                    setupDefaultStatuses()
                }
            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (сеть, парсинг и т.д.)
                println("❌ Исключение при загрузке статусов: ${e.message}")

                // 🔹 Показываем ошибку пользователю (если Activity ещё активен)
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@order_detail_Activity,
                        title = "Ошибка загрузки",
                        message = ErrorHandler.handleException(e)
                    )
                }

                // 🔹 Используем дефолтные статусы
                setupDefaultStatuses()
            }
        }
    }

    /**
     * ⚙️ НАСТРОЙКА SPINNER С ПОЛУЧЕННЫМИ СТАТУСАМИ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Создаёт адаптер для Spinner с названиями статусов
     * - Устанавливает текущий статус заказа как выбранный в Spinner
     * - Настраивает обработчик выбора нового статуса
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь видел список доступных статусов
     * - Чтобы текущий статус заказа был выделен в списке
     * - Чтобы при выборе нового статуса он сохранялся в переменной selectedStatusId
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Список статусов пуст → функция вернётся без изменений
     * - Текущий статус не найден в списке → выберем первый доступный
     * - Ошибка в UI → приложение не упадёт (безопасная работа с null)
     */
    private fun setupSpinner() {
        // 🔹 Проверка: есть ли данные для отображения
        if (statusOrders.isEmpty()) {
            println("⚠️ Список статусов пуст, пропускаем настройку Spinner")
            return
        }

        // 🔹 Создаём список названий статусов для отображения в Spinner
        val statusNames = statusOrders.map { it.statusName ?: "Без названия" }

        // 🔹 Создаём адаптер для Spinner (стандартный Android-адаптер)
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            statusNames
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)

        // 🔹 Привязываем адаптер к Spinner в UI
        binding.spinnerStatusName.adapter = adapter

        // 🔹 Устанавливаем текущий статус заказа как выбранный в Spinner
        oldOrder.statusName?.let { currentStatusName ->
            val currentStatusIndex = statusOrders.indexOfFirst { it.statusName == currentStatusName }
            if (currentStatusIndex >= 0) {
                binding.spinnerStatusName.setSelection(currentStatusIndex)
                selectedStatusId = statusOrders[currentStatusIndex].id
                println("✅ Установлен текущий статус: $currentStatusName")
            }
        }

        // 🔹 Обработчик выбора нового статуса пользователем
        binding.spinnerStatusName.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                // 🔹 Сохраняем ID выбранного статуса для отправки на сервер
                if (position in 0 until statusOrders.size) {
                    selectedStatusId = statusOrders[position].id
                    println("🔄 Выбран новый статус: ${statusOrders[position].statusName}")
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
                // 🔹 Если ничего не выбрано — сбрасываем ID
                selectedStatusId = null
            }
        }
    }

    /**
     * 🔄 НАСТРОЙКА ДЕФОЛТНЫХ СТАТУСОВ (при ошибке загрузки)
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Создаёт список из трёх базовых статусов: "Новый", "В работе", "Готов"
     * - Вызывает setupSpinner() для отображения этих статусов
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы приложение работало даже если сервер недоступен
     * - Чтобы пользователь мог выбрать статус из минимального набора
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Spinner не настроится → покажем сообщение об ошибке
     */
    private fun setupDefaultStatuses() {
        println("⚠️ Используем дефолтные статусы")

        // 🔹 Создаём минимальный список статусов
        statusOrders = listOf(
            StatusOrderDto(id = "default-new", statusName = "Новый"),
            StatusOrderDto(id = "default-progress", statusName = "В работе"),
            StatusOrderDto(id = "default-ready", statusName = "Готов")
        )

        // 🔹 Настраиваем Spinner с дефолтными данными
        setupSpinner()
    }

    /**
     * 📥 ЗАГРУЗКА ДАННЫХ ЗАКАЗА С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения заказа по ID
     * - При успехе: сохраняет данные в oldOrder и показывает их в UI
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать пользователю актуальную информацию о заказе
     * - Чтобы иметь исходные данные для сравнения при редактировании
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Заказ не найден (404) → "Ресурс не найден"
     * - Нет доступа (403) → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету"
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param currentOrderId Уникальный ID заказа для загрузки
     */
    private fun loadOrderDetails(currentOrderId: String) {
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getOrderById(currentOrderId)

                // ✅ УСПЕХ: данные получены
                result.onSuccess { order ->
                    println("✅ Заказ загружен: ID=$currentOrderId, товар=${order.productDto?.productName}")

                    // 🔹 Сохраняем исходные данные для сравнения при редактировании
                    oldOrder = order

                    // 🔹 Показываем данные в UI
                    displayOrder(order)
                }

                // ❌ ОШИБКА: не удалось получить данные
                result.onFailure { error ->
                    println("❌ Ошибка загрузки заказа: ${error.message}")

                    // 🔹 Показываем ошибку только если Activity ещё активен
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@order_detail_Activity,
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = { finish() }  // ✅ Закрываем экран после нажатия OK
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в loadOrderDetails: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@order_detail_Activity,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
                finish()
            }
        }
    }

    /**
     * 🖼️ ОТОБРАЖЕНИЕ ДАННЫХ ЗАКАЗА В ИНТЕРФЕЙСЕ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Заполняет TextView датой, статусом, комментариями и названием товара
     * - Форматирует дату в понятный вид (dd:MM:yyyy HH:mm)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь увидел всю информацию о заказе в одном месте
     * - Чтобы дата отображалась в удобном для чтения формате
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Поля заказа пустые → покажем значения по умолчанию ("Нет данных")
     * - Ошибка в UI → приложение не упадёт (безопасная работа с null)
     *
     * @param order Объект с данными заказа от сервера
     */
    private fun displayOrder(order: OrderDto) {
        // 🔹 Дата заказа: форматируем в понятный вид
        binding.textViewDate.text = "Заказ от: ${formatDate(order.date)}"

        // 🔹 Статус заказа
        binding.textViewStatusName.text = "Статус: ${order.statusName ?: "Не указан"}"

        // 🔹 Комментарий заказчика (от пользователя)
        binding.textViewUserComment.text = "Комментарий заказчика: ${order.userComment ?: "Нет комментария"}"

        // 🔹 Комментарий исполнителя (от менеджера/админа)
        binding.textViewCustomersComment.text = "Комментарий исполнителя: ${order.customersComment ?: "Нет комментария"}"

        // 🔹 Название товара/услуги в заказе
        binding.textViewProductName.text = "Товар: ${order.productDto?.productName ?: "Неизвестный товар"}"

        println("📋 Отображён заказ: ID=${order.id}, статус=${order.statusName}")
    }

    /**
     * 📅 ФОРМАТИРОВАНИЕ ДАТЫ ЗАКАЗА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Принимает дату в ISO-формате (например: "2024-05-12T14:30:00")
     * - Преобразует её в формат dd:MM:yyyy HH:mm (например: "12:05:2024 14:30")
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы дата была понятна пользователю (не в техническом формате)
     * - Чтобы все даты в приложении отображались единообразно
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Дата null или пустая → вернём "нет даты создания"
     * - Неверный формат даты → вернём исходную строку (чтобы не потерять данные)
     *
     * @param dateString Дата в ISO-формате от сервера
     * @return Дата в формате dd:MM:yyyy HH:mm для отображения пользователю
     */
    private fun formatDate(dateString: String?): String {
        return try {
            // 🔹 Проверка: есть ли дата для форматирования
            if (dateString.isNullOrEmpty()) return "нет даты создания"

            // 🔹 Парсим дату из ISO-формата (стандартный формат API)
            val inputFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault())
            val date = inputFormat.parse(dateString)

            // 🔹 Форматируем в удобный для пользователя вид
            val outputFormat = SimpleDateFormat("dd:MM:yyyy HH:mm", Locale.getDefault())
            outputFormat.format(date ?: Date())

        } catch (e: Exception) {
            // ❌ Если парсинг не удался — возвращаем исходную строку
            println("⚠️ Ошибка форматирования даты: ${e.message}")
            dateString ?: "нет даты создания"
        }
    }

    /**
     * 💾 СОХРАНЕНИЕ ИЗМЕНЕНИЙ В ЗАКАЗЕ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Считывает новые значения из полей ввода (комментарии, статус)
     * - Создаёт объект UpdateOrderDto с обновлёнными данными
     * - Отправляет запрос на сервер для сохранения изменений
     * - При успехе: показывает сообщение и перезагружает экран
     * - При ошибке: показывает текст ошибки и оставляет режим редактирования
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы изменения, сделанные администратором/менеджером, сохранились на сервере
     * - Чтобы другие пользователи увидели обновлённый статус и комментарии
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустые обязательные поля → сервер вернёт ошибку валидации, покажем пользователю
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету", данные не потеряются
     * - Ошибка сервера → покажем текст ошибки, пользователь может попробовать снова
     */
    private fun saveChanges() {
        // 🔹 Блокируем кнопку, чтобы пользователь не нажал дважды во время запроса
        binding.ButtonSave.isEnabled = false
        binding.ButtonSave.text = "Сохранение..."

        lifecycleScope.launch {
            try {
                // 🔹 Считываем новые значения из полей ввода
                val newCustomersComment = binding.editTextCustomersComment.text?.toString()?.trim()
                val newUserComment = binding.editTextUserComment.text?.toString()?.trim()

                // ✅ ИСПРАВЛЕНО: Гарантируем non-null String для statusOrderId
                val finalStatusId = (selectedStatusId ?: run {
                    // Ищем ID статуса по имени из загруженного списка
                    statusOrders.find { it.statusName == oldOrder.statusName }?.id
                        ?: oldOrder.statusName  // Fallback: если не нашли, используем имя
                }).orEmpty()  // ✅ .orEmpty() превращает null в ""

                // 🔹 Создаём объект с обновлёнными данными заказа
                val editOrder = UpdateOrderDto(
                    id = oldOrder.id,
                    productId = oldOrder.productDto?.id.orEmpty(),  // ✅ Также добавляем .orEmpty() для безопасности
                    statusOrderId = finalStatusId,  // ✅ Теперь точно String, не String?
                    customersComment = newCustomersComment ?: oldOrder.customersComment,
                    userComment = newUserComment ?: oldOrder.userComment
                )

                println("📤 Отправка обновления заказа: ID=${editOrder.id}, статус=${editOrder.statusOrderId}")

                // 🔹 Отправляем запрос на сервер
                val response = RetrofitClient.apiService.updateOrder(editOrder)

                // ✅ УСПЕХ: сервер принял изменения
                if (response.isSuccessful) {
                    println("✅ Заказ обновлён успешно")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@order_detail_Activity,
                            title = "Успех",
                            message = "✅ Изменения сохранены",
                            onPositive = {
                                isEditMode = false
                                loadOrderDetails(currentOrderId)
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
                            context = this@order_detail_Activity,
                            title = "Ошибка сохранения",
                            message = error
                        )
                    }
                }

            } catch (e: Exception) {
                println("❌ ИСКЛЮЧЕНИЕ в saveChanges: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@order_detail_Activity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                // ✅ Разблокируем кнопку в любом случае
                binding.ButtonSave.isEnabled = true
                binding.ButtonSave.text = "Сохранить"
            }
        }
    }

    /**
     * 🗑️ ПОДТВЕРЖДЕНИЕ УДАЛЕНИЯ ЗАКАЗА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает диалог подтверждения: "Вы уверены, что хотите удалить этот заказ?"
     * - При нажатии "Удалить": вызывает performDeleteOrder()
     * - При нажатии "Отмена": ничего не делает (безопасный отказ)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы предотвратить случайное удаление заказа (необратимое действие)
     * - Чтобы пользователь осознанно подтвердил удаление
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Диалог не покажется, если Activity уже закрывается (проверка внутри ErrorHandler)
     */
    private fun deleteOrder() {
        // 🔹 Показываем диалог подтверждения
        AlertDialog.Builder(this)
            .setTitle("Удаление заказа")
            .setMessage("Вы уверены, что хотите удалить этот заказ? Это действие нельзя отменить.")
            .setPositiveButton("Удалить") { _, _ ->
                // ✅ Пользователь подтвердил — выполняем удаление
                performDeleteOrder(currentOrderId)
            }
            .setNegativeButton("Отмена", null)  // ❌ Пользователь отменил — ничего не делаем
            .setCancelable(true)  // ✅ Можно закрыть диалог нажатием вне области
            .show()
    }

    /**
     * 🗑️ ВЫПОЛНЕНИЕ УДАЛЕНИЯ ЗАКАЗА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для удаления заказа по ID
     * - При успехе: показывает сообщение и закрывает экран
     * - При ошибке: показывает текст ошибки, экран остаётся открытым
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог удалить ошибочно созданные или неактуальные заказы
     * - Чтобы данные на сервере соответствовали тому, что видят пользователи
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Заказ не найден (уже удалён) → "Ресурс не найден"
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету", заказ не удалится
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param currentOrderId Уникальный ID заказа для удаления
     */
    private fun performDeleteOrder(currentOrderId: String) {
        lifecycleScope.launch {
            try {
                println("🗑️ Удаление заказа: ID=$currentOrderId")

                // 🔹 Блокируем UI на время удаления (опционально)
                binding.buttonDelete.isEnabled = false

                // 🔹 Отправляем запрос на удаление
                val response = RetrofitClient.apiService.deleteOrderById(currentOrderId)

                println("📥 Ответ сервера: код=${response.code()}")

                // ✅ УСПЕХ: заказ удалён
                if (response.isSuccessful) {
                    println("✅ Заказ удалён успешно")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@order_detail_Activity,
                            title = "Удалено",
                            message = "✅ Заказ успешно удалён",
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
                            context = this@order_detail_Activity,
                            title = "Ошибка удаления",
                            message = error
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ ИСКЛЮЧЕНИЕ в performDeleteOrder: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@order_detail_Activity,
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
}