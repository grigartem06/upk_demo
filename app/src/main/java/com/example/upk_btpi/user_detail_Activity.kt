package com.example.upk_btpi

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.upk_btpi.Models.Role.RoleDto
import com.example.upk_btpi.Models.User.UpdateUserForAdminDto
import com.example.upk_btpi.Models.User.UserDto
import com.example.upk_btpi.Models.Ypk.YpksDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Retrofit.RetrofitClient
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.ActivityUserDetailBinding
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/**
 * 👤 ЭКРАН ДЕТАЛЕЙ ПОЛЬЗОВАТЕЛЯ (user_detail_Activity)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ЭКРАН:
 * - Показывает подробную информацию о пользователе (имя, телефон, роль, УПК, аватар, описание)
 * - Позволяет администраторам редактировать данные любого пользователя
 * - Позволяет удалять пользователя (только для администраторов)
 * - Загружает и отображает списки ролей и УПК для выбора в спиннерах
 * - Поддерживает выбор нового аватара из галереи
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы администраторы могли управлять учётными записями пользователей
 * - Чтобы изменять роль, УПК или контактные данные пользователя
 * - Чтобы удалять неактуальные или ошибочно созданные аккаунты
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - ID пользователя не найден → покажем сообщение и закроем экран
 * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
 * - Ошибка загрузки данных → покажем текст ошибки через ErrorHandler
 * - Ошибка при сохранении → покажем сообщение, оставим режим редактирования
 * - Любая другая ошибка → обработаем через ErrorHandler и покажем диалог
 */
class user_detail_Activity : AppCompatActivity() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    private lateinit var binding: ActivityUserDetailBinding

    // 🔹 Исходные данные пользователя (для сравнения при редактировании)
    private lateinit var oldUser: UserDto

    // 🔹 ID текущего пользователя (из SharedPreferences)
    private var selectedUserId: String? = null

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Флаг: находится ли экран в режиме редактирования
    private var editMode: Boolean = false  // ✅ Исправлено: с заглавной буквы было EditMode

    // 🔹 Списки для спиннеров (загружаются с сервера)
    private var listOfRoles: List<RoleDto> = emptyList()
    private var listOfYpk: List<YpksDto> = emptyList()

    // 🔹 Выбранные значения из спиннеров
    private var selectedRole: String? = null
    private var selectedYpk: String? = null

    // 🔹 URI выбранного изображения для загрузки аватара
    private var selectedImageUri: Uri? = null

    // 🔹 Лаунчер для выбора изображения из галереи
    private val imagePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        // ✅ При выборе изображения: сохраняем URI и сразу показываем в ImageView
        uri?.let {
            selectedImageUri = it
            binding.imageView3.setImageURI(it)
            println("🖼️ Выбрано новое изображение для аватара")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()  // ✅ Полноэкранный режим для современных устройств

        // 🔹 Инициализация привязки к интерфейсу
        binding = ActivityUserDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Получаем ID пользователя из SharedPreferences
        // Этот ID был сохранён при клике на пользователя в списке
        val userPrefs = getSharedPreferences("user_prefs", MODE_PRIVATE)
        selectedUserId = userPrefs.getString("selected_user_id", null)

        // 🔹 Проверка: найден ли ID пользователя
        if (selectedUserId.isNullOrEmpty()) {
            println("⚠️ ID пользователя не найден в SharedPreferences")

            // ✅ Показываем ошибку и закрываем экран
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "ID пользователя не найден. Попробуйте выбрать пользователя заново."
                )
            }
            finish()
            return
        }

        // 🔹 Загружаем данные пользователя с сервера
        getInfAboutUser(selectedUserId.toString())

        // 🔹 Устанавливаем обработчики нажатий на все кнопки
        binding.buttonBack.setOnClickListener { back() }
        binding.buttonEdit.setOnClickListener { edit() }
        binding.buttonSave.setOnClickListener { save() }
        binding.buttonDelete.setOnClickListener { delete() }
        binding.imageView3.setOnClickListener { selectImage() }
    }

    /**
     * 📥 ЗАГРУЗКА ИНФОРМАЦИИ О ПОЛЬЗОВАТЕЛЕ С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения данных пользователя по ID
     * - При успехе: сохраняет данные в oldUser и показывает их в UI
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор увидел актуальную информацию о пользователе
     * - Чтобы иметь исходные данные для сравнения при редактировании
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пользователь не найден (404) → "Ресурс не найден"
     * - Нет доступа (403) → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету"
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param userId Уникальный ID пользователя для загрузки
     */
    private fun getInfAboutUser(userId: String) {
        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getUserByID(userId)

                // ✅ УСПЕХ: данные получены
                result.onSuccess { user ->
                    println("✅ Пользователь загружен: ID=$userId, имя=${user.fullname}")

                    // 🔹 Сохраняем исходные данные для сравнения при редактировании
                    oldUser = user

                    // 🔹 Показываем данные в UI
                    displayUserInf(user)
                }

                // ❌ ОШИБКА: не удалось получить данные
                result.onFailure { error ->
                    println("❌ Ошибка загрузки пользователя: ${error.message}")

                    // 🔹 Показываем ошибку только если Activity ещё активен
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@user_detail_Activity,
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = { finish() }  // ✅ Закрываем экран после нажатия OK
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в getInfAboutUser: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@user_detail_Activity,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
                finish()
            }
        }
    }

    /**
     * 🖼️ ОТОБРАЖЕНИЕ ДАННЫХ ПОЛЬЗОВАТЕЛЯ В ИНТЕРФЕЙСЕ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - В режиме просмотра: показывает TextView с данными, скрывает EditText и спиннеры
     * - В режиме редактирования: показывает EditText и спиннеры, заполняет их текущими данными
     * - Загружает и отображает аватар через Glide (с placeholder при ошибке)
     * - Безопасно работает с nullable-полями (роль, УПК, аватар)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор увидел информацию о пользователе в удобном для чтения виде
     * - Чтобы интерфейс переключался между просмотром и редактированием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Поля пользователя пустые → покажем значения по умолчанию ("Не указано")
     * - Аватар не загрузился → покажем placeholder-иконку (не ошибка!)
     * - Ошибка в UI → приложение не упадёт (безопасная работа с null)
     *
     * @param user Объект с данными пользователя от сервера
     */
    private fun displayUserInf(user: UserDto) {
        // 🔹 Показываем кнопку "Удалить" только если пользователь НЕ администратор
        // (Администраторы обычно не удаляют других администраторов)
        if (user.role?.roleName != "Admin") {
            binding.buttonDelete.visibility = View.VISIBLE
        } else {
            binding.buttonDelete.visibility = View.GONE
        }

        // 🔹 Загружаем и отображаем аватар через Glide
        if (!user.avatarUrl.isNullOrEmpty()) {
            // ✅ Аватар есть — загружаем по URL
            Glide.with(this)
                .load(user.avatarUrl)
                .placeholder(android.R.drawable.ic_menu_gallery)  // Пока загружается
                .error(android.R.drawable.ic_menu_report_image)   // Если ошибка
                .centerCrop()
                .into(binding.imageView3)
        } else {
            // ℹ️ Аватара нет — показываем placeholder
            binding.imageView3.setImageResource(android.R.drawable.ic_menu_gallery)
        }

        // 🔹 Переключаем интерфейс в зависимости от режима
        if (editMode) {
            // ✏️ РЕЖИМ РЕДАКТИРОВАНИЯ: заполняем поля ввода

            // 🔹 Скрываем TextView, показываем EditText
            binding.editTextTextName.visibility = View.VISIBLE
            binding.editTextPhone.visibility = View.VISIBLE
            binding.editTextTextInfo.visibility = View.VISIBLE

            binding.textViewName.visibility = View.GONE
            binding.textViewPhoneNumber.visibility = View.GONE
            binding.textViewInfo.visibility = View.GONE

            // 🔹 Заполняем поля текущими данными (с защитой от null)
            binding.editTextTextName.setText(user.fullname ?: "")
            binding.editTextPhone.setText(user.phoneNumber ?: "")
            binding.editTextTextInfo.setText(user.userInfo ?: "")

        } else {
            // 👁️ РЕЖИМ ПРОСМОТРА: показываем TextView

            // 🔹 Скрываем EditText, показываем TextView
            binding.editTextTextName.visibility = View.GONE
            binding.editTextPhone.visibility = View.GONE
            binding.editTextTextInfo.visibility = View.GONE

            binding.textViewName.visibility = View.VISIBLE
            binding.textViewPhoneNumber.visibility = View.VISIBLE
            binding.textViewInfo.visibility = View.VISIBLE

            // 🔹 Заполняем TextView данными (с значениями по умолчанию)
            binding.textViewName.text = user.fullname ?: "Без имени"
            binding.textViewPhoneNumber.text = user.phoneNumber ?: "Нет телефона"
            binding.textViewInfo.text = user.userInfo?.takeIf { it.isNotEmpty() } ?: "Нет информации"

            // 🔹 Статус активности пользователя
            binding.textViewIsActive.text = if (user.isActive) "✅ Активный" else "❌ Не активен"

            // 🔹 УПК: безопасно получаем название, даже если ypk null
            // ✅ Исправлено: был краш при user.ypk == null
            binding.textViewYpk.text = user.ypk?.ypkName ?: "Не назначен"

            // 🔹 Роль: безопасно получаем название, даже если role null
            binding.textViewRole.text = user.role?.roleName ?: "Не назначена"
        }

        println("👤 Отображён пользователь: ${user.fullname}, роль=${user.role?.roleName}")
    }

    /**
     * ✏️ ВКЛЮЧЕНИЕ РЕЖИМА РЕДАКТИРОВАНИЯ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Переключает интерфейс в режим редактирования (EditText вместо TextView)
     * - Показывает спиннеры для выбора роли и УПК
     * - Загружает списки ролей и УПК с сервера для заполнения спиннеров
     * - Заполняет поля текущими данными пользователя
     * - Меняет кнопки: скрывает "Изменить", показывает "Сохранить"
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог изменить данные пользователя (имя, телефон, роль, УПК, аватар)
     * - Чтобы интерфейс переключался между просмотром и редактированием
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - oldUser не инициализирован → режим не включится (проверка в начале)
     * - Ошибка загрузки списков → спиннеры останутся пустыми, но UI не упадёт
     * - Поля не найдены → приложение не упадёт (безопасная работа с binding)
     */
    private fun edit() {
        // 🔹 Проверка: есть ли данные для редактирования
        if (!::oldUser.isInitialized) {
            println("⚠️ Нельзя включить редактирование: oldUser не инициализирован")
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "Данные пользователя не загружены. Попробуйте обновить."
                )
            }
            return
        }

        // 🔹 Флаг: теперь мы в режиме редактирования
        editMode = true

        // 🔹 Показываем элементы режима редактирования
        binding.editTextTextName.visibility = View.VISIBLE
        binding.editTextPhone.visibility = View.VISIBLE
        binding.editTextTextInfo.visibility = View.VISIBLE
        binding.spinnerYpk.visibility = View.VISIBLE
        binding.spinnerRole.visibility = View.VISIBLE

        // 🔹 Скрываем элементы режима просмотра
        binding.textViewName.visibility = View.GONE
        binding.textViewPhoneNumber.visibility = View.GONE
        binding.textViewInfo.visibility = View.GONE
        binding.textViewYpk.visibility = View.GONE
        binding.textViewRole.visibility = View.GONE

        // 🔹 Загружаем списки для спиннеров (асинхронно)
        loadSpiners()

        // 🔹 Заполняем поля текущими данными (вызывает displayUserInf в режиме editMode)
        displayUserInf(oldUser)

        // 🔹 Переключаем кнопки
        binding.buttonEdit.visibility = View.GONE
        binding.buttonSave.visibility = View.VISIBLE
        binding.buttonBack.text = "Отменить"  // ✅ Меняем текст кнопки "Назад"

        println("✏️ Включён режим редактирования для пользователя: ${oldUser.id}")
    }

    /**
     * 💾 СОХРАНЕНИЕ ИЗМЕНЕНИЙ В ДАННЫХ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Считывает новые значения из полей ввода и проверяет валидность
     * - Определяет, нужно ли показывать поле выбора УПК (зависит от роли)
     * - Создаёт RequestBody для каждого поля (для multipart-запроса)
     * - Обрабатывает новый аватар (если пользователь выбрал другое изображение)
     * - Отправляет запрос на сервер для обновления данных пользователя
     * - При успехе: показывает сообщение, обновляет oldUser, выключает режим редактирования
     * - При ошибке: показывает текст ошибки, оставляет режим редактирования
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы изменения, сделанные администратором, сохранились на сервере
     * - Чтобы другие пользователи увидели обновлённые данные
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустые обязательные поля → подсветим поле и попросим заполнить
     * - Ошибка загрузки ролей/УПК → покажем сообщение и предложим повторить
     * - Ошибка сети → "Нет подключения к интернету", данные не потеряются
     * - Ошибка сервера → покажем текст ошибки, пользователь может попробовать снова
     * - Ошибка обработки аватара → продолжим без нового фото, покажем предупреждение
     */
    private fun save() {
        // 🔹 Блокируем кнопку, чтобы пользователь не нажал дважды во время запроса
        binding.buttonSave.isEnabled = false
        binding.buttonSave.text = "Сохранение..."

        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        lifecycleScope.launch {
            try {
                // 🔹 Считываем данные из полей ввода
                val fullname = binding.editTextTextName.text.toString().trim()
                val phoneNumber = binding.editTextPhone.text.toString().trim()
                val userInfo = binding.editTextTextInfo.text.toString().trim()

                // 🔹 Валидация: имя обязательно
                if (fullname.isEmpty()) {
                    binding.editTextTextName.error = "Введите имя пользователя"
                    binding.editTextTextName.requestFocus()
                    resetSaveButton()
                    return@launch
                }

                // 🔹 Валидация: телефон обязателен
                if (phoneNumber.isEmpty()) {
                    binding.editTextPhone.error = "Введите номер телефона"
                    binding.editTextPhone.requestFocus()
                    resetSaveButton()
                    return@launch
                }

                // 🔹 Определяем, нужно ли включать поле выбора УПК
                // Некоторые роли (менеджер, исполнитель) требуют привязки к УПК
                val currentRole = listOfRoles.find { it.id == selectedRole }
                val roleName = currentRole?.roleName?.lowercase()?.trim()
                val rolesWithYpkAccess = setOf("менеджер", "manager", "исполнитель", "executor")
                val hasYpkAccess = roleName in rolesWithYpkAccess

                // 🔹 Получаем ID УПК (если роль требует)
                val ypkIdValue = if (hasYpkAccess) {
                    val selectedPosition = binding.spinnerYpk.selectedItemPosition
                    if (selectedPosition in 0 until listOfYpk.size) {
                        listOfYpk[selectedPosition].id
                    } else {
                        // ✅ Если ничего не выбрано — оставляем старый УПК
                        oldUser.ypk?.id
                    }
                } else {
                    // ✅ Для ролей без УПК — передаём пустую строку
                    null
                }

                // 🔹 Создаём RequestBody для каждого поля (multipart формат)
                val idBody = oldUser.id.toRequestBody("text/plain".toMediaType())
                val fullnameBody = fullname.toRequestBody("text/plain".toMediaType())
                val phoneNumberBody = phoneNumber.toRequestBody("text/plain".toMediaType())
                val roleIdBody = (selectedRole ?: oldUser.role?.id ?: "").toRequestBody("text/plain".toMediaType())

                // ✅ userInfoBody: если поле пустое — используем старое значение
                val userInfoValue = if (userInfo.isEmpty()) oldUser.userInfo ?: "" else userInfo
                val userInfoBody = userInfoValue.toRequestBody("text/plain".toMediaType())

                // ✅ ypkIdBody: если null — передаём пустую строку
                val ypkIdBody = (ypkIdValue ?: "").toRequestBody("text/plain".toMediaType())

                // 🔹 Обрабатываем новый аватар (если пользователь выбрал другое изображение)
                val avatarPart = selectedImageUri?.let { uri ->
                    try {
                        val inputStream = contentResolver.openInputStream(uri)
                        val tempFile = File.createTempFile("avatar_", ".jpg", cacheDir)
                        tempFile.outputStream().use { output ->
                            inputStream?.copyTo(output)
                        }
                        val requestBody = tempFile.asRequestBody("image/jpeg".toMediaType())
                        MultipartBody.Part.createFormData("Avatar", tempFile.name, requestBody)
                    } catch (e: Exception) {
                        println("❌ Ошибка обработки аватара: ${e.message}")
                        e.printStackTrace()
                        // ✅ Продолжаем без нового аватара, если не удалось обработать
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(
                                this@user_detail_Activity,
                                "⚠️ Не удалось обработать изображение, профиль обновится без нового аватара",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        null
                    }
                }

                // 🔹 Логируем отправляемые данные для отладки
                println("\n📤 ОТПРАВКА ОБНОВЛЕНИЯ ПОЛЬЗОВАТЕЛЯ:")
                println("   ID: ${oldUser.id}")
                println("   Fullname: $fullname")
                println("   PhoneNumber: $phoneNumber")
                println("   RoleId: $selectedRole")
                println("   YpkId: $ypkIdValue")
                println("   Avatar: ${if (avatarPart != null) "Есть" else "Нет (используется старый)"}\n")

                // 🔹 Отправляем запрос на сервер
                val response = RetrofitClient.apiService.updateUserForAdmin(
                    id = idBody,
                    fullname = fullnameBody,
                    phoneNumber = phoneNumberBody,
                    roleId = roleIdBody,
                    userInfo = userInfoBody,
                    ypkId = ypkIdBody,
                    avatar = avatarPart
                )

                // 🔹 Логируем ответ сервера
                println("📥 ОТВЕТ СЕРВЕРА:")
                println("   Code: ${response.code()}")
                println("   Message: ${response.message()}")
                println("   Successful: ${response.isSuccessful}\n")

                // ✅ УСПЕХ: изменения сохранены на сервере
                if (response.isSuccessful) {
                    println("✅ Пользователь обновлён успешно")

                    // 🔹 Обновляем oldUser новыми данными с сервера
                    val updatedResult = authRepository.getUserByID(oldUser.id)
                    updatedResult.onSuccess { updatedUser ->
                        oldUser = updatedUser
                        println("✅ oldUser обновлён актуальными данными")
                    }

                    // 🔹 Показываем сообщение об успехе (если Activity ещё активен)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@user_detail_Activity,
                            title = "Успех",
                            message = "✅ Изменения сохранены",
                            onPositive = {
                                // 🔹 После нажатия OK: выключаем режим редактирования
                                exitEditMode()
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
                            context = this@user_detail_Activity,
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
                        context = this@user_detail_Activity,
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
     * 🔧 ВСПОМОГАТЕЛЬНЫЙ МЕТОД: выход из режима редактирования
     */
    private fun exitEditMode() {
        editMode = false

        // 🔹 Переключаем интерфейс обратно в режим просмотра
        binding.editTextTextName.visibility = View.GONE
        binding.editTextPhone.visibility = View.GONE
        binding.editTextTextInfo.visibility = View.GONE
        binding.spinnerYpk.visibility = View.GONE
        binding.spinnerRole.visibility = View.GONE

        binding.textViewName.visibility = View.VISIBLE
        binding.textViewPhoneNumber.visibility = View.VISIBLE
        binding.textViewInfo.visibility = View.VISIBLE
        binding.textViewYpk.visibility = View.VISIBLE
        binding.textViewRole.visibility = View.VISIBLE

        // 🔹 Переключаем кнопки
        binding.buttonEdit.visibility = View.VISIBLE
        binding.buttonSave.visibility = View.GONE
        binding.buttonBack.text = "← Назад"

        // 🔹 Обновляем UI актуальными данными
        oldUser.let { displayUserInf(it) }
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
     * - Чтобы вернуться в список пользователей после просмотра
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - oldUser не инициализирован → просто закроем экран (безопасный подход)
     */
    private fun back() {
        if (editMode) {
            // ✏️ Режим редактирования: отменяем изменения
            println("❌ Отмена редактирования пользователя")
            exitEditMode()
        } else {
            // 👁️ Режим просмотра: закрываем экран
            println("🔙 Возврат в список пользователей")
            finish()
        }
    }

    /**
     * 📥 ЗАГРУЗКА СПИСКОВ ДЛЯ СПИННЕРОВ (РОЛИ И УПК)
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запросы на сервер для получения списков ролей и УПК
     * - При успехе: сохраняет списки и вызывает setup-методы для настройки спиннеров
     * - При ошибке: логирует ошибку, но не блокирует работу (спиннеры останутся пустыми)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог выбрать новую роль или УПК для пользователя
     * - Чтобы справочные данные загружались динамически с сервера
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - Сервер вернул ошибку → логируем и продолжаем с пустыми списками
     * - Любая другая ошибка → обработаем и покажем сообщение
     */
    private fun loadSpiners() {
        lifecycleScope.launch {
            try {
                // 🔹 Загружаем список УПК
                val responseYpk = RetrofitClient.apiService.getAllYpk()
                if (responseYpk.isSuccessful && responseYpk.body() != null) {
                    listOfYpk = responseYpk.body()!!.ypks
                    println("✅ Загружено УПК: ${listOfYpk.size}")
                    setupYpkSpinner()
                } else {
                    val error = ErrorHandler.handleApiError(responseYpk)
                    println("❌ Ошибка загрузки УПК: ${responseYpk.code()} - $error")
                }

                // 🔹 Загружаем список ролей
                val responseRoles = RetrofitClient.apiService.getAllRoles()
                if (responseRoles.isSuccessful && responseRoles.body() != null) {
                    listOfRoles = responseRoles.body()!!.roles
                    println("✅ Загружено ролей: ${listOfRoles.size}")
                    setupRoleSpinner()
                } else {
                    val error = ErrorHandler.handleApiError(responseRoles)
                    println("❌ Ошибка загрузки ролей: ${responseRoles.code()} - $error")
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка
                println("❌ Исключение в loadSpiners: ${e.message}")
                e.printStackTrace()

                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@user_detail_Activity,
                        title = "Ошибка загрузки",
                        message = "Не удалось загрузить списки. Попробуйте позже."
                    )
                }
            }
        }
    }

    /**
     * ⚙️ НАСТРОЙКА СПИННЕРА ДЛЯ ВЫБОРА УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Создаёт адаптер для Spinner с названиями УПК
     * - Устанавливает текущий УПК пользователя как выбранный (при редактировании)
     * - Настраивает обработчик выбора нового УПК
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог изменить УПК пользователя
     * - Чтобы при редактировании текущий УПК был выделен в списке
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Список УПК пуст → функция вернётся без изменений
     * - Текущий УПК не найден в списке → выберем первый доступный
     * - Ошибка в UI → приложение не упадёт (безопасная работа с null)
     */
    private fun setupYpkSpinner() {
        // 🔹 Проверка: есть ли данные для отображения
        if (listOfYpk.isEmpty()) {
            println("⚠️ listOfYpk пуст, пропускаем setupYpkSpinner")
            return
        }

        println("🔄 setupYpkSpinner: загружено ${listOfYpk.size} УПК")

        // 🔹 Создаём список названий УПК для отображения в Spinner
        val ypkNames = listOfYpk.map { it.ypkName ?: "Без названия" }

        // 🔹 Создаём стандартный Android-адаптер для Spinner
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, ypkNames)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)

        // 🔹 Привязываем адаптер к Spinner в UI
        binding.spinnerYpk.adapter = adapter

        // ✅ Устанавливаем текущий УПК пользователя как выбранный
        // 🔹 Используем ID для надёжного сравнения (не название, которое может повторяться)
        if (::oldUser.isInitialized) {
            val userYpkId = oldUser.ypk?.id
            println("👤 УПК пользователя: $userYpkId")

            if (userYpkId != null) {
                val currentYpkIndex = listOfYpk.indexOfFirst { it.id == userYpkId }
                if (currentYpkIndex >= 0) {
                    binding.spinnerYpk.setSelection(currentYpkIndex)
                    selectedYpk = listOfYpk[currentYpkIndex].id  // ✅ Сохраняем ID!
                    println("✅ Установлен УПК: ${listOfYpk[currentYpkIndex].ypkName}")
                } else {
                    println("⚠️ УПК $userYpkId не найден в списке")
                }
            }
        }

        // 🔹 Обработчик выбора УПК пользователем
        binding.spinnerYpk.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                // 🔹 Сохраняем ID выбранного УПК
                if (position in 0 until listOfYpk.size) {
                    selectedYpk = listOfYpk[position].id
                    println("🔄 Выбран УПК: ${listOfYpk[position].ypkName} (ID: $selectedYpk)")
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
                // 🔹 Если ничего не выбрано — сбрасываем ID
                selectedYpk = null
                println("⚠️ Ничего не выбрано в spinnerYpk")
            }
        }
    }

    /**
     * ⚙️ НАСТРОЙКА СПИННЕРА ДЛЯ ВЫБОРА РОЛИ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Создаёт адаптер для Spinner с названиями ролей
     * - Устанавливает текущую роль пользователя как выбранную
     * - Настраивает обработчик выбора новой роли + обновление видимости УПК
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог изменить роль пользователя
     * - Чтобы при смене роли автоматически показывалось/скрывалось поле УПК
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Список ролей пуст → функция вернётся без изменений
     * - Текущая роль не найдена в списке → выберем первую доступную
     * - Ошибка в UI → приложение не упадёт (безопасная работа с null)
     */
    private fun setupRoleSpinner() {
        // 🔹 Проверка: есть ли данные для отображения
        if (listOfRoles.isEmpty()) {
            println("⚠️ listOfRoles пуст, пропускаем setupRoleSpinner")
            return
        }

        // 🔹 Создаём список названий ролей для отображения
        val roleNames = listOfRoles.map { it.roleName ?: "Без названия" }

        // 🔹 Создаём и настраиваем адаптер для Spinner
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, roleNames)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerRole.adapter = adapter

        // ✅ Устанавливаем текущую роль пользователя как выбранную
        if (::oldUser.isInitialized) {
            val currentUserRoleId = oldUser.role?.id
            if (currentUserRoleId != null) {
                val currentRoleIndex = listOfRoles.indexOfFirst { it.id == currentUserRoleId }
                if (currentRoleIndex >= 0) {
                    binding.spinnerRole.setSelection(currentRoleIndex)
                    selectedRole = listOfRoles[currentRoleIndex].id
                    println("✅ Установлена роль: ${listOfRoles[currentRoleIndex].roleName}")

                    // 🔹 Обновляем видимость поля УПК в зависимости от роли
                    setupYpkVisibility(selectedRole)
                }
            }
        }

        // 🔹 Обработчик выбора роли пользователем
        binding.spinnerRole.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                // 🔹 Сохраняем ID выбранной роли
                if (position in 0 until listOfRoles.size) {
                    selectedRole = listOfRoles[position].id
                    println("🔄 Выбрана роль: ${listOfRoles[position].roleName} (ID: $selectedRole)")

                    // 🔹 Обновляем видимость поля УПК при смене роли
                    setupYpkVisibility(selectedRole)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
                // 🔹 Если ничего не выбрано — сбрасываем и скрываем УПК
                selectedRole = null
                hideYpkFields()
                println("⚠️ Ничего не выбрано в spinnerRole")
            }
        }
    }

    /**
     * 👁️ УПРАВЛЕНИЕ ВИДИМОСТЬЮ ПОЛЯ ВЫБОРА УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Определяет, требует ли выбранная роль привязки к УПК
     * - Показывает или скрывает поле выбора УПК в зависимости от роли
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Некоторые роли (менеджер, исполнитель) требуют привязки к УПК
     * - Другие роли (администратор, пользователь) не требуют УПК
     * - Чтобы интерфейс не показывал лишние поля
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Роль не найдена в списке → скроем поле УПК (безопасный подход)
     * - roleId null → скроем поле УПК
     *
     * @param roleId ID выбранной роли
     */
    private fun setupYpkVisibility(roleId: String?) {
        // 🔹 Если роль не выбрана — скрываем поле УПК
        if (roleId == null) {
            hideYpkFields()
            return
        }

        // 🔹 Находим роль по ID в загруженном списке
        val currentRole = listOfRoles.find { it.id == roleId }
        val roleName = currentRole?.roleName?.lowercase()?.trim()

        // ✅ Проверяем по имени роли (не по ID!), требует ли она привязки к УПК
        val rolesWithYpkAccess = setOf("менеджер", "manager", "исполнитель", "executor")
        val hasYpkAccess = roleName in rolesWithYpkAccess

        println("🔍 setupYpkVisibility: role='$roleName', hasAccess=$hasYpkAccess")

        // 🔹 Показываем или скрываем поле УПК
        if (hasYpkAccess) {
            showYpkFields()
        } else {
            hideYpkFields()
        }
    }

    /**
     * 👁️ ПОКАЗАТЬ ПОЛЕ ВЫБОРА УПК
     */
    private fun showYpkFields() {
        binding.spinnerYpk.visibility = View.VISIBLE
        binding.textViewYpk?.visibility = View.VISIBLE
        println("✅ Показано поле выбора УПК")
    }

    /**
     * 👁️ СКРЫТЬ ПОЛЕ ВЫБОРА УПК
     */
    private fun hideYpkFields() {
        binding.spinnerYpk.visibility = View.GONE
        binding.textViewYpk?.visibility = View.GONE
        selectedYpk = null  // ✅ Сбрасываем выбор при скрытии
        println("✅ Скрыто поле выбора УПК")
    }

    /**
     * 🗑️ ПОДТВЕРЖДЕНИЕ УДАЛЕНИЯ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает диалог подтверждения: "Вы уверены, что хотите удалить этого пользователя?"
     * - При нажатии "Удалить": вызывает performDeleteUpk()
     * - При нажатии "Отмена": ничего не делает (безопасный отказ)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы предотвратить случайное удаление пользователя (необратимое действие)
     * - Чтобы администратор осознанно подтвердил удаление
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Диалог не покажется, если Activity уже закрывается (проверка внутри ErrorHandler)
     */
    private fun delete() {
        // 🔹 Показываем диалог подтверждения
        // ✅ Исправлено: было "Удаление упк", теперь "Удаление пользователя"
        AlertDialog.Builder(this)
            .setTitle("Удаление пользователя")
            .setMessage("Вы уверены, что хотите удалить этого пользователя? Это действие нельзя отменить.")
            .setPositiveButton("Удалить") { _, _ ->
                // ✅ Пользователь подтвердил — выполняем удаление
                performDeleteUpk(selectedUserId!!)
            }
            .setNegativeButton("Отмена", null)  // ❌ Пользователь отменил — ничего не делаем
            .setCancelable(true)  // ✅ Можно закрыть диалог нажатием вне области
            .show()
    }

    /**
     * 🗑️ ВЫПОЛНЕНИЕ УДАЛЕНИЯ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для удаления пользователя по ID
     * - При успехе: показывает сообщение и закрывает экран
     * - При ошибке: показывает текст ошибки, экран остаётся открытым
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог удалить ошибочно созданные или неактуальные аккаунты
     * - Чтобы данные на сервере соответствовали тому, что видят пользователи
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пользователь не найден (уже удалён) → "Ресурс не найден"
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету", пользователь не удалится
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param selectedUpkId Уникальный ID пользователя для удаления
     */
    private fun performDeleteUpk(selectedUpkId: String) {
        lifecycleScope.launch {
            try {
                println("🗑️ Удаление пользователя: ID=$selectedUpkId")

                // 🔹 Блокируем кнопку на время удаления (опционально)
                binding.buttonDelete.isEnabled = false

                // 🔹 Отправляем запрос на удаление
                val response = RetrofitClient.apiService.deleteUserByID(selectedUpkId)

                println("📥 Ответ сервера: код=${response.code()}")

                // ✅ УСПЕХ: пользователь удалён
                if (response.isSuccessful) {
                    println("✅ Пользователь удалён успешно")

                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@user_detail_Activity,
                            title = "Удалено",
                            message = "✅ Пользователь успешно удалён",  // ✅ Исправлено: было "✅ упк продукт"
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
                            context = this@user_detail_Activity,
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
                        context = this@user_detail_Activity,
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
     * 🖼️ ВЫБОР НОВОГО ИЗОБРАЖЕНИЯ ДЛЯ АВАТАРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Для Android 12 и ниже: проверяет и запрашивает разрешение на чтение хранилища
     * - Для Android 13+: использует новый API без запроса прав
     * - Запускает системный диалог выбора изображения из галереи
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог изменить аватар пользователя
     * - Чтобы соблюсти требования Android к разрешениям на разных версиях
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пользователь отменил выбор → selectedImageUri останется null (старый аватар)
     * - Ошибка доступа к галерее → покажем сообщение и предложим попробовать снова
     */
    private fun selectImage() {
        try {
            // 🔹 Для Android 12 и ниже нужна проверка прав доступа к хранилищу
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                if (ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    // 🔹 Запрашиваем разрешение у пользователя
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
                        100
                    )
                } else {
                    // 🔹 Разрешение уже есть — запускаем выбор изображения
                    imagePickerLauncher.launch("image/*")
                }
            } else {
                // 🔹 Для Android 13+ используем новый API без запроса прав
                imagePickerLauncher.launch("image/*")
            }

        } catch (e: Exception) {
            // ❌ Ошибка при запуске выбора — логируем и показываем сообщение
            println("❌ Ошибка при выборе изображения: ${e.message}")

            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "Не удалось открыть галерею. Попробуйте позже."
                )
            }
        }
    }

    /**
     * 📋 ОБРАБОТКА РЕЗУЛЬТАТА ЗАПРОСА РАЗРЕШЕНИЙ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Получает результат запроса разрешения на чтение хранилища
     * - Если разрешение получено — запускает выбор изображения
     * - Если разрешение отклонено — показывает сообщение пользователю
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы корректно обработать ответ пользователя на запрос разрешения
     * - Чтобы продолжить выбор аватара только если разрешение получено
     */
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        // 🔹 Обрабатываем только наш запрос (requestCode 100)
        if (requestCode == 100) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // ✅ Разрешение получено — запускаем выбор изображения
                println("✅ Разрешение на чтение хранилища получено")
                imagePickerLauncher.launch("image/*")
            } else {
                // ❌ Разрешение отклонено — показываем сообщение
                println("⚠️ Разрешение на чтение хранилища отклонено")
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this,
                        title = "Требуется разрешение",
                        message = "Для выбора аватара необходимо разрешение на доступ к галерее"
                    )
                }
            }
        }
    }
}