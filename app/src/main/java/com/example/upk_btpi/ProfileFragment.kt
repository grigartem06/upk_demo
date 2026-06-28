package com.example.upk_btpi

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.example.upk_btpi.Adapters.UserAdapter
import com.example.upk_btpi.Models.User.UpdateUserDto
import com.example.upk_btpi.Models.User.UserDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Retrofit.RetrofitClient
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.FragmentProfileBinding
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/**
 * 👤 ФРАГМЕНТ ПРОФИЛЯ ПОЛЬЗОВАТЕЛЯ (ProfileFragment)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ФРАГМЕНТ:
 * - Показывает информацию о текущем пользователе (имя, телефон, роль, аватар, описание)
 * - Позволяет пользователю редактировать свои данные (имя, телефон, описание, аватар)
 * - Показывает список всех пользователей (только для Admin)
 * - Позволяет выйти из аккаунта или отменить редактирование
 * - Загружает и отображает аватар пользователя через Glide
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы пользователь видел и мог управлять своей учётной записью
 * - Чтобы администраторы могли просматривать и управлять другими пользователями
 * - Чтобы интерфейс автоматически подстраивался под роль пользователя
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - ID пользователя не найден → покажем сообщение и предложим войти заново
 * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
 * - Ошибка загрузки профиля → покажем текст ошибки через ErrorHandler
 * - Ошибка при сохранении → покажем сообщение, оставим режим редактирования
 * - Любая другая ошибка → обработаем безопасно и покажем диалог
 */
class ProfileFragment : Fragment() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    // Nullable-тип + геттер: предотвращает утечки памяти при уничтожении фрагмента
    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!  // ✅ Безопасный доступ к binding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Флаг: находится ли экран в режиме редактирования
    var isEditMode = false

    // 🔹 Исходные данные пользователя (для сравнения при редактировании)
    private var oldUser: UserDto? = null

    // 🔹 ID текущего пользователя (из SharedPreferences)
    var nowUserID: String? = null

    // 🔹 Роль текущего пользователя (Admin/Manager/DefaultUser)
    var role: String? = null

    // 🔹 Токен авторизации (если нужен для отдельных запросов)
    var token: String? = null

    // 🔹 URI выбранного изображения для загрузки аватара
    private var selectedImageUri: Uri? = null

    // 🔹 Лаунчер для выбора изображения из галереи
    private val imagePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        // ✅ При выборе изображения: сохраняем URI и сразу показываем в ImageView
        uri?.let {
            selectedImageUri = it
            binding.imageView4.setImageURI(it)
            println("🖼️ Выбрано новое изображение для аватара")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        // 🔹 Инициализация привязки к интерфейсу
        // inflate() создаёт View из XML-разметки FragmentProfile
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root  // ✅ Возвращаем корневой View фрагмента
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 🔹 Получаем данные пользователя из SharedPreferences
        // Эти данные были сохранены при входе в систему
        val prefs = requireContext().getSharedPreferences("auth_prefs", 0)
        nowUserID = prefs.getString("user_id", null)
        role = prefs.getString("user_role", null)
        token = prefs.getString("auth_token", null)

        // 🔹 Загружаем профиль текущего пользователя с сервера
        loadUserProfile()

        // 🔹 Для Admin: загружаем список всех пользователей для управления
        if (role == "Admin") {
            println("👑 Admin: загружаем список всех пользователей")
            loadAllUser()
        } else {
            // 👤 Обычный пользователь: скрываем список пользователей
            binding.recyclerViewUsers.visibility = View.GONE
        }

        // 🔹 Кнопка "Выход" / "Отмена" — меняет действие в зависимости от режима
        binding.buttonLogOut.setOnClickListener {
            if (!isEditMode) {
                // ✅ Режим просмотра: выход из аккаунта
                logoutUser()
            } else {
                // ✏️ Режим редактирования: отмена изменений
                cancelEditMode()
            }
        }

        // 🔹 Кнопка "Изменить" / "Сохранить" — переключает режимы
        binding.buttonEdit.setOnClickListener {
            if (isEditMode) {
                // ✅ Сохраняем изменения
                saveUserProfileChanges()
            } else {
                // ✏️ Включаем режим редактирования
                enableEditMode()
            }
        }
    }

    /**
     * 🔐 ВЫХОД ИЗ АККАУНТА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Очищает все сохранённые данные пользователя из SharedPreferences
     * - Перенаправляет на экран регистрации (MainActivity)
     * - Закрывает текущую активность
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог безопасно выйти из системы
     * - Чтобы следующие пользователи не получили доступ к чужому аккаунту
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Очистка не удалась → всё равно перенаправим на вход (безопасный подход)
     * - Activity уже закрыта → проверка isAdded предотвратит краш
     */
    private fun logoutUser() {
        try {
            println("🚪 Выход из аккаунта")

            // 🔹 Очищаем все данные авторизации
            val prefs = requireContext().getSharedPreferences("auth_prefs", 0)
            prefs.edit().clear().apply()

            // 🔹 Переходим на экран регистрации
            val intent = Intent(requireContext(), MainActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            startActivity(intent)

            // 🔹 Закрываем текущую активность
            requireActivity().finish()

        } catch (e: Exception) {
            // ❌ Ошибка при выходе — логируем и всё равно перенаправляем
            println("❌ Ошибка при выходе: ${e.message}")

            // ✅ Даже при ошибке — перенаправляем на вход (безопасный подход)
            try {
                val intent = Intent(requireContext(), MainActivity::class.java)
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                startActivity(intent)
                requireActivity().finish()
            } catch (e2: Exception) {
                println("❌ Критическая ошибка при перенаправлении: ${e2.message}")
            }
        }
    }

    /**
     * ❌ ОТМЕНА РЕЖИМА РЕДАКТИРОВАНИЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Возвращает интерфейс в режим просмотра
     * - Обновляет данные в UI из oldUser (отменяет несохранённые изменения)
     * - Перезагружает фрагмент для сброса состояния
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог отказаться от внесения изменений
     * - Чтобы несохранённые данные не попали на сервер
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Навигация не удалась → просто обновим UI вручную
     * - Fragment уже уничтожен → проверка isAdded предотвратит краш
     */
    private fun cancelEditMode() {
        try {
            println("❌ Отмена редактирования профиля")

            // 🔹 Сбрасываем флаг режима редактирования
            isEditMode = false
            binding.buttonEdit.text = "Изменить"
            binding.buttonLogOut.text = "Выйти"

            // 🔹 Убираем обработчик клика по аватару
            binding.imageView4.setOnClickListener(null)

            // 🔹 Возвращаем поля ввода в режим только для чтения
            changeOfAccess(false)

            // 🔹 Обновляем UI данными из oldUser (если есть)
            oldUser?.let { user ->
                binding.editTextTextName.setText(user.fullname)
                binding.editTextTextPhone.setText(user.phoneNumber)
                binding.editTextTextInf.setText(user.userInfo ?: "")

                // 🔹 Обновляем аватар
                if (user.avatarUrl.isNullOrEmpty()) {
                    Glide.with(requireContext())
                        .load(android.R.drawable.ic_menu_gallery)
                        .centerCrop()
                        .into(binding.imageView4)
                } else {
                    Glide.with(requireContext())
                        .load(user.avatarUrl)
                        .placeholder(android.R.drawable.ic_menu_gallery)
                        .error(android.R.drawable.stat_notify_error)
                        .centerCrop()
                        .into(binding.imageView4)
                }
            }

        } catch (e: Exception) {
            // ❌ Ошибка при отмене — логируем и показываем сообщение
            println("❌ Ошибка при отмене редактирования: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось отменить изменения. Попробуйте обновить экран."
                )
            }
        }
    }

    /**
     * ✏️ ВКЛЮЧЕНИЕ РЕЖИМА РЕДАКТИРОВАНИЯ ПРОФИЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Меняет текст кнопок: "Изменить" → "Сохранить", "Выйти" → "Отмена"
     * - Делает поля ввода редактируемыми (фокус, курсор, клики)
     * - Разрешает выбор нового аватара при клике на изображение
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог изменить свои данные (имя, телефон, описание, аватар)
     * - Чтобы интерфейс переключался между просмотром и редактированием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Поля не найдены → приложение не упадёт (безопасная работа с binding)
     * - oldUser null → режим не включится (проверка в saveUserProfileChanges)
     */
    private fun enableEditMode() {
        println("✏️ Включение режима редактирования профиля")

        // 🔹 Флаг: теперь мы в режиме редактирования
        isEditMode = true

        // 🔹 Меняем текст кнопок
        binding.buttonEdit.text = "Сохранить изменения"
        binding.buttonLogOut.text = "Отмена"

        // 🔹 Разрешаем выбор нового аватара при клике на изображение
        binding.imageView4.setOnClickListener { selectImage() }

        // 🔹 Делаем поля ввода редактируемыми
        changeOfAccess(true)

        // 🔹 Устанавливаем фокус на первое поле для удобства
        binding.editTextTextName.requestFocus()
    }

    /**
     * 🔧 ПЕРЕКЛЮЧЕНИЕ ДОСТУПА К ПОЛЯМ ВВОДА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Включает или выключает возможность редактирования для полей: имя, телефон, описание
     * - Управляет свойствами: focusable, clickable, cursorVisible
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы в режиме просмотра пользователь не мог случайно изменить данные
     * - Чтобы в режиме редактирования поля были доступны для ввода
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Поля не найдены → приложение не упадёт (безопасная работа с binding)
     *
     * @param isEditMode true = разрешить редактирование, false = только просмотр
     */
    fun changeOfAccess(isEditMode: Boolean) {
        // 🔹 Поле "Имя"
        binding.editTextTextName.apply {
            isFocusable = isEditMode
            isFocusableInTouchMode = isEditMode
            isClickable = isEditMode
            isCursorVisible = isEditMode
            // ✅ В режиме просмотра: убираем фокус и скрываем клавиатуру
            if (!isEditMode) {
                clearFocus()
            }
        }

        // 🔹 Поле "Телефон"
        binding.editTextTextPhone.apply {
            isFocusable = isEditMode
            isFocusableInTouchMode = isEditMode
            isClickable = isEditMode
            isCursorVisible = isEditMode
            if (!isEditMode) {
                clearFocus()
            }
        }

        // 🔹 Поле "Описание"
        binding.editTextTextInf.apply {
            isFocusable = isEditMode
            isFocusableInTouchMode = isEditMode
            isClickable = isEditMode
            isCursorVisible = isEditMode
            if (!isEditMode) {
                clearFocus()
            }
        }

        println("🔧 Доступ к полям: ${if (isEditMode) "редактирование" else "только просмотр"}")
    }

    /**
     * 📥 ЗАГРУЗКА ПРОФИЛЯ ПОЛЬЗОВАТЕЛЯ С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Проверяет, что ID пользователя найден в SharedPreferences
     * - Если ID есть — вызывает loadUserInf() для загрузки данных
     * - Если ID нет — показывает ошибку и предлагает войти заново
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы отобразить актуальную информацию о пользователе
     * - Чтобы иметь исходные данные для сравнения при редактировании
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - ID не найден → покажем "user_id не найден" и предложим войти
     * - Пользователь не авторизован → перенаправим на экран входа
     *
     * @see loadUserInf
     */
    fun loadUserProfile() {
        // 🔹 Проверка: найден ли ID пользователя
        if (nowUserID.isNullOrEmpty()) {
            println("⚠️ user_id не найден в SharedPreferences")

            // ✅ Показываем ошибку и предлагаем войти заново
            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка авторизации",
                    message = "Пользователь не авторизован. Пожалуйста, войдите в систему.",
                    onPositive = {
                        // ✅ После нажатия OK — переходим на экран входа
                        val intent = Intent(requireContext(), com.example.upk_btpi.Entry::class.java)
                        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        startActivity(intent)
                        requireActivity().finish()
                    }
                )
            }
            return
        }

        // ✅ ID найден — загружаем данные пользователя
        loadUserInf()
    }

    /**
     * 📥 ЗАГРУЗКА ДАННЫХ ПОЛЬЗОВАТЕЛЯ И ОБНОВЛЕНИЕ UI
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения данных пользователя по ID
     * - При успехе: заполняет поля UI данными, загружает аватар через Glide
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     * - Для Admin: после загрузки профиля загружает список всех пользователей
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь увидел свою актуальную информацию в профиле
     * - Чтобы аватар отображался корректно (с placeholder при ошибке загрузки)
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пользователь не найден (404) → "Ресурс не найден"
     * - Нет доступа (403) → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету"
     * - Аватар не загрузился → покажем placeholder-иконку (не ошибка!)
     * - Любая другая ошибка → обработаем через ErrorHandler
     */
    fun loadUserInf() {
        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер
                val response = RetrofitClient.apiService.getUserByID(nowUserID.toString())

                // ✅ УСПЕХ: данные получены
                if (response.isSuccessful && response.body() != null) {
                    val user = response.body()!!
                    println("✅ Профиль загружен: ID=${user.id}, имя=${user.fullname}")

                    // 🔹 Сохраняем исходные данные для сравнения при редактировании
                    oldUser = user

                    // 🔹 Заполняем поля UI данными пользователя
                    binding.editTextTextName.setText(user.fullname ?: "Не указано")
                    binding.editTextTextPhone.setText(user.phoneNumber ?: "Не указано")
                    binding.editTextTextRole.setText(role ?: "Не указана")

                    // 🔹 Загружаем и отображаем аватар через Glide
                    if (user.avatarUrl.isNullOrEmpty()) {
                        // ℹ️ Аватара нет — показываем placeholder
                        println("ℹ️ Аватар не указан, показываем placeholder")
                        Glide.with(requireContext())
                            .load(android.R.drawable.ic_menu_gallery)
                            .centerCrop()
                            .into(binding.imageView4)
                    } else {
                        // ✅ Загружаем аватар по URL
                        Glide.with(requireContext())
                            .load(user.avatarUrl)
                            .placeholder(android.R.drawable.ic_menu_gallery)  // Пока загружается
                            .error(android.R.drawable.stat_notify_error)      // Если ошибка
                            .centerCrop()
                            .into(binding.imageView4)
                    }

                    // 🔹 Описание пользователя (может быть пустым)
                    if (!user.userInfo.isNullOrEmpty()) {
                        binding.editTextTextInf.setText(user.userInfo)
                    } else {
                        binding.editTextTextInf.hint = "Добавьте информацию о себе"
                    }

                }
                // ❌ ОШИБКА: сервер вернул ошибку
                else {
                    val error = ErrorHandler.handleApiError(response)
                    println("❌ Ошибка загрузки профиля: ${response.code()} - $error")

                    if (isAdded && !isRemoving) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Ошибка загрузки",
                            message = error,
                            onPositive = { loadUserProfile() }  // ✅ Повторить при нажатии OK
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (сеть, парсинг, краш)
                println("❌ Исключение в loadUserInf: ${e.message}")
                e.printStackTrace()

                if (isAdded && !isRemoving) {
                    ErrorHandler.showDialog(
                        context = requireContext(),
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                // ✅ Для Admin: после загрузки профиля загружаем список пользователей
                // Делаем это в finally, чтобы выполнить даже при ошибке загрузки профиля
                if (role == "Admin" && isAdded && !isRemoving) {
                    loadAllUser()
                }
            }
        }
    }

    /**
     * 💾 СОХРАНЕНИЕ ИЗМЕНЕНИЙ В ПРОФИЛЕ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Считывает новые значения из полей ввода (имя, телефон, описание)
     * - Загружает список ролей для получения roleId по названию роли
     * - Создаёт RequestBody для каждого поля (для multipart-запроса)
     * - Обрабатывает новый аватар (если пользователь выбрал другое изображение)
     * - Отправляет запрос на сервер для обновления данных пользователя
     * - При успехе: показывает сообщение, обновляет oldUser, выключает режим редактирования
     * - При ошибке: показывает текст ошибки, оставляет режим редактирования
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы изменения, сделанные пользователем, сохранились на сервере
     * - Чтобы другие пользователи увидели обновлённые данные
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустые обязательные поля → подсветим поле и попросим заполнить
     * - Ошибка загрузки ролей → используем дефолтный roleId или покажем ошибку
     * - Ошибка сети → "Нет подключения к интернету", данные не потеряются
     * - Ошибка сервера → покажем текст ошибки, пользователь может попробовать снова
     * - Ошибка обработки аватара → продолжим без нового фото, покажем предупреждение
     */
    private fun saveUserProfileChanges() {
        // 🔹 Проверка: есть ли данные для обновления
        if (oldUser == null) {
            println("⚠️ Нельзя сохранить: oldUser is null")
            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Данные пользователя не загружены. Попробуйте обновить профиль."
                )
            }
            return
        }

        // 🔹 Блокируем кнопку, чтобы пользователь не нажал дважды во время запроса
        binding.buttonEdit.isEnabled = false
        binding.buttonEdit.text = "Сохранение..."

        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        lifecycleScope.launch {
            try {
                // 🔹 Загружаем список ролей для получения roleId
                // Это нужно, потому что API ожидает roleId, а у нас есть только название роли
                val rolesResponse = RetrofitClient.apiService.getAllRoles()
                if (!rolesResponse.isSuccessful || rolesResponse.body() == null) {
                    println("❌ Ошибка загрузки ролей: ${rolesResponse.code()}")

                    if (isAdded && !isRemoving) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Ошибка",
                            message = "Не удалось загрузить список ролей. Попробуйте позже."
                        )
                    }
                    // ✅ Разблокируем кнопку и выходим
                    binding.buttonEdit.isEnabled = true
                    binding.buttonEdit.text = "Сохранить изменения"
                    return@launch
                }

                // 🔹 Находим roleId по названию текущей роли пользователя
                val roles = rolesResponse.body()!!.roles
                val currentRole = roles.find {
                    it.roleName?.equals(role, ignoreCase = true) == true
                }
                val roleId = currentRole?.id ?: ""

                if (roleId.isEmpty()) {
                    println("⚠️ Роль '$role' не найдена в списке, используем пустой roleId")
                }

                // 🔹 Считываем новые значения из полей ввода
                val newFullname = binding.editTextTextName.text.toString().trim()
                val newPhoneNumber = binding.editTextTextPhone.text.toString().trim()
                val newUserInfo = binding.editTextTextInf.text.toString().trim()

                // 🔹 Валидация: имя не должно быть пустым
                if (newFullname.isEmpty()) {
                    binding.editTextTextName.error = "Введите ваше имя"
                    binding.editTextTextName.requestFocus()
                    binding.buttonEdit.isEnabled = true
                    binding.buttonEdit.text = "Сохранить изменения"
                    return@launch
                }

                // 🔹 Валидация: телефон не должен быть пустым
                if (newPhoneNumber.isEmpty()) {
                    binding.editTextTextPhone.error = "Введите номер телефона"
                    binding.editTextTextPhone.requestFocus()
                    binding.buttonEdit.isEnabled = true
                    binding.buttonEdit.text = "Сохранить изменения"
                    return@launch
                }

                // 🔹 Поля для смены пароля (опционально, сейчас пустые)
                // ⚠️ В будущем можно добавить UI для ввода старого/нового пароля
                val oldPassword = ""  // Пусто = не менять пароль
                val newPassword = ""  // Пусто = не менять пароль

                // 🔹 Создаём RequestBody для каждого поля (multipart формат)
                val idBody = oldUser!!.id.toRequestBody("text/plain".toMediaType())

                val oldPasswordBody = if (oldPassword.isNotEmpty()) {
                    oldPassword.toRequestBody("text/plain".toMediaType())
                } else {
                    null  // ✅ Если пусто — не отправляем поле (сервер не будет менять пароль)
                }

                val newPasswordBody = if (newPassword.isNotEmpty()) {
                    newPassword.toRequestBody("text/plain".toMediaType())
                } else {
                    null  // ✅ Если пусто — не отправляем поле
                }

                val fullnameBody = newFullname.toRequestBody("text/plain".toMediaType())
                val phoneNumberBody = newPhoneNumber.toRequestBody("text/plain".toMediaType())
                val userInfoBody = newUserInfo.toRequestBody("text/plain".toMediaType())
                val isActiveBody = (oldUser?.isActive ?: true)
                    .toString()
                    .toRequestBody("text/plain".toMediaType())

                // 🔹 Обрабатываем новый аватар (если пользователь выбрал другое изображение)
                val avatarPart = selectedImageUri?.let { uri ->
                    try {
                        val inputStream = requireContext().contentResolver.openInputStream(uri)
                        val tempFile = File.createTempFile("avatar_", ".jpg", requireContext().cacheDir)
                        tempFile.outputStream().use { output ->
                            inputStream?.copyTo(output)
                        }
                        val requestBody = tempFile.asRequestBody("image/jpeg".toMediaType())
                        MultipartBody.Part.createFormData("avatar", tempFile.name, requestBody)
                    } catch (e: Exception) {
                        println("❌ Ошибка обработки аватара: ${e.message}")
                        e.printStackTrace()
                        // ✅ Продолжаем без нового аватара, если не удалось обработать
                        if (isAdded && !isRemoving) {
                            Toast.makeText(
                                requireContext(),
                                "⚠️ Не удалось обработать изображение, профиль обновится без нового аватара",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        null
                    }
                }

                println("\n📤 ОТПРАВКА ОБНОВЛЕНИЯ ПРОФИЛЯ:")
                println("   ID: ${oldUser!!.id}")
                println("   Fullname: $newFullname")
                println("   PhoneNumber: $newPhoneNumber")
                println("   RoleId: $roleId")
                println("   Avatar: ${if (avatarPart != null) "Есть" else "Нет (используется старый)"}\n")

                // 🔹 Отправляем запрос на сервер
                val response = RetrofitClient.apiService.updateUser(
                    id = idBody,
                    oldPassword = oldPasswordBody,
                    newPassword = newPasswordBody,
                    fullname = fullnameBody,
                    phoneNumber = phoneNumberBody,
                    userInfo = userInfoBody,
                    isActive = isActiveBody,
                    avatar = avatarPart
                )

                // ✅ УСПЕХ: изменения сохранены на сервере
                if (response.isSuccessful) {
                    println("✅ Профиль обновлён успешно")

                    // 🔹 Обновляем oldUser новыми данными с сервера
                    val updatedResponse = RetrofitClient.apiService.getUserByID(oldUser!!.id)
                    if (updatedResponse.isSuccessful && updatedResponse.body() != null) {
                        oldUser = updatedResponse.body()
                        println("✅ oldUser обновлён актуальными данными")
                    }

                    // 🔹 Показываем сообщение об успехе (если Fragment ещё активен)
                    if (isAdded && !isRemoving) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Успех",
                            message = "✅ Изменения сохранены",
                            onPositive = {
                                // 🔹 После нажатия OK: выключаем режим редактирования
                                isEditMode = false
                                binding.buttonEdit.text = "Изменить"
                                binding.buttonLogOut.text = "Выйти"
                                binding.imageView4.setOnClickListener(null)
                                changeOfAccess(false)

                                // 🔹 Обновляем UI актуальными данными
                                oldUser?.let { user ->
                                    binding.editTextTextName.setText(user.fullname)
                                    binding.editTextTextPhone.setText(user.phoneNumber)
                                    binding.editTextTextInf.setText(user.userInfo ?: "")

                                    if (user.avatarUrl.isNullOrEmpty()) {
                                        Glide.with(requireContext())
                                            .load(android.R.drawable.ic_menu_gallery)
                                            .centerCrop()
                                            .into(binding.imageView4)
                                    } else {
                                        Glide.with(requireContext())
                                            .load(user.avatarUrl)
                                            .placeholder(android.R.drawable.ic_menu_gallery)
                                            .error(android.R.drawable.stat_notify_error)
                                            .centerCrop()
                                            .into(binding.imageView4)
                                    }
                                }
                            }
                        )
                    }
                }
                // ❌ ОШИБКА: сервер вернул ошибку
                else {
                    val error = ErrorHandler.handleApiError(response)
                    println("❌ ОШИБКА обновления: ${response.code()} - $error")

                    if (isAdded && !isRemoving) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Ошибка сохранения",
                            message = error
                        )
                    }
                    // ⚠️ Не выключаем isEditMode — пользователь может исправить и попробовать снова
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ ИСКЛЮЧЕНИЕ в saveUserProfileChanges: ${e.message}")
                e.printStackTrace()

                if (isAdded && !isRemoving) {
                    ErrorHandler.showDialog(
                        context = requireContext(),
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                // ✅ Разблокируем кнопку в любом случае (успех или ошибка)
                binding.buttonEdit.isEnabled = true
                binding.buttonEdit.text = if (isEditMode) "Сохранить изменения" else "Изменить"
            }
        }
    }

    /**
     * 👥 ЗАГРУЗКА СПИСКА ВСЕХ ПОЛЬЗОВАТЕЛЕЙ (ДЛЯ ADMIN)
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения списка всех пользователей
     * - При успехе: создаёт или обновляет адаптер списка, показывает данные
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     * - При пустом списке: показывает "Пользователей нет"
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог видеть и управлять всеми пользователями системы
     * - Чтобы можно было перейти к редактированию конкретного пользователя
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - Недостаточно прав → покажем "Доступ запрещён"
     * - Пустой список → покажем "Пользователей нет" (это не ошибка!)
     * - Любая другая ошибка → обработаем через ErrorHandler
     */
    fun loadAllUser() {
        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getALLUsers()

                // ✅ УСПЕХ: список пользователей получен
                result.onSuccess { response ->
                    val users = response.users
                    println("✅ Загружено пользователей: ${users.size}")

                    // 🔹 Проверка: пустой список или есть данные?
                    if (users.isEmpty()) {
                        // ℹ️ Это не ошибка — просто пока нет других пользователей
                        println("ℹ️ Список пользователей пуст")

                        if (isAdded && !isRemoving) {
                            Toast.makeText(
                                requireContext(),
                                "Пользователей нет",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        // ✅ Скрываем RecyclerView, если список пуст
                        binding.recyclerViewUsers.visibility = View.GONE
                    } else {
                        // ✅ Есть пользователи — отображаем их в списке

                        // 🔹 Настраиваем RecyclerView
                        binding.recyclerViewUsers.apply {
                            visibility = View.VISIBLE
                            layoutManager = LinearLayoutManager(requireContext())
                            setHasFixedSize(true)

                            // 🔹 Создаём или обновляем адаптер
                            adapter = UserAdapter(users) { user ->
                                OnUserClick(user)  // ✅ Обработчик клика по пользователю
                            }
                        }
                    }
                }

                // ❌ ОШИБКА: не удалось получить список пользователей
                result.onFailure { error ->
                    println("❌ Ошибка загрузки пользователей: ${error.message}")

                    if (isAdded && !isRemoving) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = { loadAllUser() }  // ✅ Повторить при нажатии OK
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ Критическая ошибка в loadAllUser: ${e.message}")
                e.printStackTrace()

                if (isAdded && !isRemoving) {
                    ErrorHandler.showDialog(
                        context = requireContext(),
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
            }
        }
    }

    /**
     * 👆 ОБРАБОТКА КЛИКА ПО ПОЛЬЗОВАТЕЛЮ В СПИСКЕ (ADMIN)
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет ID выбранного пользователя в SharedPreferences
     * - Открывает экран редактирования пользователя (user_detail_Activity)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог просмотреть и отредактировать данные другого пользователя
     * - Чтобы на экране деталей знать, какого именно пользователя показывать
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить ID → покажем ошибку, но всё равно попробуем открыть экран
     * - Экран деталей не найден → приложение не упадёт (безопасный Intent)
     * - Fragment уже уничтожен → проверка isAdded предотвратит краш
     *
     * @param user Объект пользователя, на которого нажал администратор
     */
    private fun OnUserClick(user: UserDto) {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = requireContext().getSharedPreferences("user_prefs", 0)

            // 🔹 Сохраняем ID пользователя, чтобы экран деталей знал, что показывать
            prefs.edit().apply {
                putString("selected_user_id", user.id)
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("🔗 Переход к пользователю: ID=${user.id}, имя=${user.fullname}")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), com.example.upk_btpi.user_detail_Activity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при переходе к пользователю: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось открыть профиль пользователя. Попробуйте позже."
                )
            }
        }
    }

    /**
     * 🖼️ ВЫБОР НОВОГО ИЗОБРАЖЕНИЯ ДЛЯ АВАТАРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запускает системный диалог выбора изображения из галереи
     * - При выборе: URI сохраняется в selectedImageUri и сразу отображается в ImageView
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог изменить свой аватар в профиле
     * - Чтобы сразу видеть превью выбранного изображения перед сохранением
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пользователь отменил выбор → selectedImageUri останется null (старый аватар)
     * - Ошибка доступа к галерее → покажем сообщение и предложим попробовать снова
     */
    private fun selectImage() {
        try {
            // 🔹 Запускаем системный диалог выбора изображения
            // Результат обрабатывается в imagePickerLauncher
            imagePickerLauncher.launch("image/*")
            println("🖼️ Запущен выбор изображения для аватара")
        } catch (e: Exception) {
            // ❌ Ошибка при запуске выбора — логируем и показываем сообщение
            println("❌ Ошибка при выборе изображения: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось открыть галерею. Попробуйте позже."
                )
            }
        }
    }

    /**
     * 🧹 ОЧИСТКА РЕСУРСОВ ПРИ УНИЧТОЖЕНИИ ФРАГМЕНТА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Обнуляет привязку к UI (_binding = null)
     * - Предотвращает утечки памяти (memory leaks)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы Android мог освободить память, занятую View-элементами
     * - Чтобы избежать ошибок "Fragment not attached" при асинхронных операциях
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ НЕ СДЕЛАТЬ:
     * - Утечка памяти: фрагмент останется в памяти даже после закрытия
     * - Ошибки при попытке обратиться к уничтоженным View
     */
    override fun onDestroyView() {
        super.onDestroyView()
        // ✅ Обнуляем binding, чтобы избежать утечек памяти
        _binding = null
        println("🧹 ProfileFragment: ресурсы очищены")
    }
}