package com.example.upk_btpi

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.upk_btpi.Models.Product.ProductDto
import com.example.upk_btpi.Models.StatusProduct.StatusProductDto
import com.example.upk_btpi.Models.Ypk.YpksDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Retrofit.RetrofitClient
import com.example.upk_btpi.Utils.ErrorHandler
import com.example.upk_btpi.databinding.ActivityProductDetailBinding
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/**
 * 🛍️ ЭКРАН ДЕТАЛЕЙ ТОВАРА/УСЛУГИ (ProductDetailActivity)
 *
 * ✅ ЛОГИКА РЕДАКТИРОВАНИЯ ПО РОЛЯМ:
 * - Admin: может редактировать любой продукт
 * - Manager: может редактировать ТОЛЬКО продукты своего УПК (product.ypkId == currentUserYpkId)
 * - DefaultUser: не может редактировать (только просмотр и заказ)
 *
 * ✅ ЛОГИКА СОЗДАНИЯ:
 * - Manager: автоматически подставляется его УПК, выбор скрыт
 * - Admin: может выбрать любой УПК из списка
 */
class ProductDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProductDetailBinding
    private val authRepository = AuthRepository()
    private var currentProductId: String? = null
    private var oldProduct: ProductDto? = null
    private var ypksList: List<YpksDto> = emptyList()
    private var statusProductsList: List<StatusProductDto> = emptyList()
    private var selectedYpkId: String? = null
    private var selectedStatusProductId: String? = null
    private var selectedImageUri: Uri? = null

    // ✅ ПЕРЕМЕННЫЕ ДЛЯ ФИЛЬТРАЦИИ ПО УПК
    private var currentUserRole: String? = null
    private var currentUserYpkId: String? = null  // УПК текущего пользователя (для менеджера)

    private val imagePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        selectedImageUri = uri
        uri?.let {
            Glide.with(this@ProductDetailActivity)
                .load(it)
                .placeholder(android.R.drawable.ic_menu_gallery)
                .error(android.R.drawable.ic_menu_report_image)
                .into(binding.imageViewPhoto)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityProductDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Получаем ID товара
        val productPrefs = getSharedPreferences("product_prefs", MODE_PRIVATE)
        currentProductId = productPrefs.getString("selected_product_id", null)

        // 🔹 Проверка ID товара
        if (currentProductId.isNullOrEmpty()) {
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this,
                    title = "Ошибка",
                    message = "ID продукта не найден"
                )
            }
            finish()
            return
        }

        // 🔹 Получаем роль и УПК текущего пользователя
        val authPrefs = getSharedPreferences("auth_prefs", MODE_PRIVATE)
        currentUserRole = authPrefs.getString("user_role", "DefaultUser")
        currentUserYpkId = authPrefs.getString("user_ypk_id", null)  // ✅ Получаем УПК из кэша

        // 🔹 Загружаем справочные данные
        loadYpks()
        loadStatusProducts()

        // 🔹 Определяем режим
        if (currentProductId == "add_new_product") {
            setupUIForNewProduct()
        } else {
            loadProductInfo(currentProductId!!)
        }

        // 🔹 Настраиваем видимость по роли
        setupClickListeners()
    }

    // ==================== 🔘 ОБРАБОТЧИКИ КНОПОК ====================

    private fun setupClickListeners() {
        binding.buttonEdit.setOnClickListener { enableEditMode() }
        binding.buttonSave.setOnClickListener {
            if (currentProductId == "add_new_product") {
                addNewProduct()
            } else {
                updateProduct()
            }
        }
        binding.buttonOrder.setOnClickListener { placeOrder() }
        binding.buttonBack.setOnClickListener { finish() }

        binding.imageViewPhoto.setOnClickListener {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                if (ContextCompat.checkSelfPermission(
                        this,
                        android.Manifest.permission.READ_EXTERNAL_STORAGE
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE),
                        100
                    )
                } else {
                    imagePickerLauncher.launch("image/*")
                }
            } else {
                imagePickerLauncher.launch("image/*")
            }
        }

        binding.buttonDelete.setOnClickListener { delete() }
    }

    // ==================== 📥 ЗАГРУЗКА СПРАВОЧНИКОВ ====================

    private fun loadYpks() {
        lifecycleScope.launch {
            try {
                val result = authRepository.getAllUpks()
                result.onSuccess { response ->
                    ypksList = response.ypks
                    if (ypksList.isNotEmpty() && !isFinishing && !isDestroyed) {
                        setupYpkSpinner()
                    }
                }
                result.onFailure { error ->
                    println("❌ Ошибка загрузки УПК: ${error.message}")
                    ypksList = listOf(
                        YpksDto(id = "default-ypk", ypkName = "УПК по умолчанию", description = "", isActive = true)
                    )
                    if (!isFinishing && !isDestroyed) setupYpkSpinner()
                }
            } catch (e: Exception) {
                ypksList = listOf(
                    YpksDto(id = "default-ypk", ypkName = "УПК по умолчанию", description = "", isActive = true)
                )
            }
        }
    }

    private fun loadStatusProducts(retryCount: Int = 0) {
        lifecycleScope.launch {
            try {
                val result = authRepository.getAllStatusProducts()
                result.onSuccess { response ->
                    statusProductsList = response.statusProducts
                    if (statusProductsList.isNotEmpty() && !isFinishing && !isDestroyed) {
                        setupStatusProductSpinner()
                    }
                }
                result.onFailure { error ->
                    if (retryCount < 2) {
                        kotlinx.coroutines.delay(1000)
                        loadStatusProducts(retryCount + 1)
                    } else {
                        statusProductsList = listOf(
                            StatusProductDto(id = "default-editing", statusName = "Черновик"),
                            StatusProductDto(id = "default-publish", statusName = "Опубликовано")
                        )
                        if (!isFinishing && !isDestroyed) setupStatusProductSpinner()
                    }
                }
            } catch (e: Exception) {
                if (retryCount < 2) {
                    kotlinx.coroutines.delay(1000)
                    loadStatusProducts(retryCount + 1)
                } else {
                    statusProductsList = listOf(
                        StatusProductDto(id = "default-editing", statusName = "Черновик"),
                        StatusProductDto(id = "default-publish", statusName = "Опубликовано")
                    )
                }
            }
        }
    }

    private fun setupYpkSpinner() {
        if (ypksList.isEmpty()) return

        val ypkNames = ypksList.map { it.ypkName ?: "Без названия" }.toMutableList()
        ypkNames.add(0, "Выберите УПК")

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, ypkNames)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerYpk.adapter = adapter

        binding.spinnerYpk.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position > 0 && position - 1 < ypksList.size) {
                    selectedYpkId = ypksList[position - 1].id
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) { selectedYpkId = null }
        }
    }

    private fun setupStatusProductSpinner() {
        if (statusProductsList.isEmpty() || !::binding.isInitialized || isFinishing || isDestroyed) return

        val statusNames = statusProductsList.map { it.statusName ?: "Без названия" }.toMutableList()
        statusNames.add(0, "Выберите статус")

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, statusNames)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerStatus.adapter = adapter

        if (oldProduct?.statusProductId != null && currentProductId != "add_new_product") {
            val statusPosition = statusProductsList.indexOfFirst { it.id == oldProduct!!.statusProductId }
            if (statusPosition >= 0) {
                binding.spinnerStatus.setSelection(statusPosition + 1)
                selectedStatusProductId = oldProduct!!.statusProductId
            }
        }

        binding.spinnerStatus.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position > 0 && position - 1 < statusProductsList.size) {
                    selectedStatusProductId = statusProductsList[position - 1].id
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) { selectedStatusProductId = null }
        }
    }

    private fun loadProductInfo(productId: String) {
        lifecycleScope.launch {
            try {
                val result = authRepository.getProductById(productId)
                result.onSuccess { product ->
                    oldProduct = product
                    displayProductInfo(product)
                }
                result.onFailure { error ->
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ProductDetailActivity,
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = { finish() }
                        )
                    }
                }
            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ProductDetailActivity,
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка"
                    )
                }
                finish()
            }
        }
    }

    // ==================== 🖼️ ОТОБРАЖЕНИЕ ДАННЫХ ПРОДУКТА ====================

    private fun displayProductInfo(product: ProductDto) {
        // 🔹 РЕЖИМ ПРОСМОТРА: показываем TextView, скрываем EditText и спиннеры
        binding.textViewProductName.visibility = View.VISIBLE
        binding.editTextProductName.visibility = View.GONE
        binding.textViewCost.visibility = View.VISIBLE
        binding.editTextCost.visibility = View.GONE
        binding.textViewProductInfo.visibility = View.VISIBLE
        binding.editTextInfo.visibility = View.GONE
        binding.textViewProductOrService.visibility = View.VISIBLE
        binding.checkBoxIsProduct.visibility = View.GONE
        binding.textViewAdress.visibility = View.VISIBLE
        binding.editTextAdress.visibility = View.GONE
        binding.spinnerYpk.visibility = View.GONE
        binding.spinnerStatus.visibility = View.GONE
        binding.textViewProductYpk.visibility = View.VISIBLE
        binding.textViewProductStatus.visibility = View.VISIBLE
        binding.buttonEdit.visibility = View.VISIBLE
        binding.buttonSave.visibility = View.GONE

        // 🔹 Заполняем TextView данными
        binding.textViewProductName.text = product.productName ?: "Без названия"
        binding.textViewCost.text = "${product.productCost} ₽"
        binding.textViewProductInfo.text = product.productInfo?.takeIf { it.isNotEmpty() } ?: "Нет описания"
        binding.textViewProductOrService.text = if (product.isProduct) "Товар" else "Услуга"
        binding.textViewAdress.text = product.adress?.takeIf { it.isNotEmpty() } ?: "Нет адреса"

        // ✅ Отображаем название УПК и статуса
        val ypkName = ypksList.find { it.id == product.ypkId }?.ypkName
        binding.textViewProductYpk.text = ypkName ?: (product.ypkId?.substring(0, 8) + "..." ?: "УПК не найден")

        val statusName = statusProductsList.find { it.id == product.statusProductId }?.statusName
        binding.textViewProductStatus.text = statusName ?: (product.statusProductId?.substring(0, 8) + "..." ?: "Статус не найден")

        // 🔹 Загружаем фото
        val photoUrl = product.photoUrl
        if (!photoUrl.isNullOrEmpty()) {
            Glide.with(this)
                .load(photoUrl)
                .placeholder(android.R.drawable.ic_menu_gallery)
                .error(android.R.drawable.ic_menu_report_image)
                .into(binding.imageViewPhoto)
        } else {
            binding.imageViewPhoto.setImageResource(android.R.drawable.ic_menu_gallery)
        }

        // ✅ ПЕРЕДАЁМ product.ypkId ДЛЯ ПРОВЕРКИ ПРАВ НА РЕДАКТИРОВАНИЕ
        setupVisibility(currentUserRole ?: "DefaultUser", product.ypkId)
    }

    // ==================== 🔐 ВИДИМОСТЬ КНОПОК ПО РОЛИ И УПК ====================

    /**
     * 🔐 НАСТРОЙКА ВИДИМОСТИ КНОПОК ПО РОЛИ И УПК
     *
     * ✅ ЛОГИКА:
     * - Admin: всегда видит "Изменить" и "Удалить"
     * - Manager: видит "Изменить" ТОЛЬКО если productYpkId == currentUserYpkId
     * - DefaultUser: не видит кнопки редактирования
     *
     * @param userRole Роль текущего пользователя
     * @param productYpkId ID УПК текущего продукта (для проверки прав менеджера)
     */
    private fun setupVisibility(userRole: String, productYpkId: String? = null) {
        when (userRole) {
            "Admin" -> {
                // 👑 Администратор: полный доступ ко всем продуктам
                binding.buttonEdit.visibility = View.VISIBLE
                binding.buttonDelete.visibility = View.VISIBLE
                binding.buttonOrder.visibility = View.VISIBLE
            }
            "Manager" -> {
                // 👔 Менеджер: может редактировать ТОЛЬКО продукты своего УПК
                val canEdit = currentUserYpkId != null && currentUserYpkId == productYpkId

                binding.buttonEdit.visibility = if (canEdit) View.VISIBLE else View.GONE
                binding.buttonDelete.visibility = View.GONE  // Менеджеры не удаляют
                binding.buttonOrder.visibility = View.VISIBLE

                if (!canEdit && productYpkId != null) {
                    println("👔 Менеджер не может редактировать продукт чужого УПК: $productYpkId")
                }
            }
            else -> {
                // 👤 Обычный пользователь: только просмотр и заказ
                binding.buttonEdit.visibility = View.GONE
                binding.buttonDelete.visibility = View.GONE
                binding.buttonOrder.visibility = View.VISIBLE
            }
        }
    }

    // ==================== ➕ СОЗДАНИЕ НОВОГО ПРОДУКТА ====================

    private fun setupUIForNewProduct() {
        // 🔹 Скрываем элементы режима просмотра
        binding.textViewProductName.visibility = View.GONE
        binding.textViewCost.visibility = View.GONE
        binding.textViewProductInfo.visibility = View.GONE
        binding.textViewProductOrService.visibility = View.GONE
        binding.textViewAdress.visibility = View.GONE
        binding.textViewProductYpk.visibility = View.GONE
        binding.textViewProductStatus.visibility = View.GONE

        // 🔹 Показываем элементы режима редактирования
        binding.editTextProductName.visibility = View.VISIBLE
        binding.editTextCost.visibility = View.VISIBLE
        binding.editTextInfo.visibility = View.VISIBLE
        binding.checkBoxIsProduct.visibility = View.VISIBLE
        binding.editTextAdress.visibility = View.VISIBLE
        binding.spinnerStatus.visibility = View.VISIBLE

        // ✅ ОБРАБОТКА УПК В ЗАВИСИМОСТИ ОТ РОЛИ
        when (currentUserRole) {
            "Manager" -> {
                // 👔 Менеджер: УПК автоматически привязан к его УПК
                if (!currentUserYpkId.isNullOrEmpty()) {
                    // ✅ УПК есть — скрываем выбор, показываем название
                    binding.spinnerYpk.visibility = View.GONE
                    binding.textViewProductYpk.visibility = View.VISIBLE
                    binding.textViewProductYpk.text = "Ваш УПК: ${ypksList.find { it.id == currentUserYpkId }?.ypkName ?: "Загрузка..."}"

                    // ✅ Автоматически подставляем ID УПК
                    selectedYpkId = currentUserYpkId
                    println("👔 Менеджер создаёт продукт для УПК: $currentUserYpkId")
                } else {
                    // ❌ УПК не назначен — показываем ошибку
                    binding.spinnerYpk.visibility = View.GONE
                    binding.textViewProductYpk.visibility = View.VISIBLE
                    binding.textViewProductYpk.text = "⚠️ УПК не назначен"

                    // ✅ Блокируем создание продукта
                    binding.buttonSave.isEnabled = false
                    println("⚠️ Менеджер без УПК не может создать продукт")
                }
            }
            else -> {
                // 👑 Admin или DefaultUser: показываем выбор УПК
                binding.spinnerYpk.visibility = View.VISIBLE
                binding.textViewProductYpk.visibility = View.GONE
            }
        }

        // 🔹 Настраиваем кнопки
        binding.buttonEdit.visibility = View.GONE
        binding.buttonSave.visibility = View.VISIBLE
        binding.buttonSave.text = "Добавить"
        binding.buttonOrder.visibility = View.GONE
        binding.buttonDelete.visibility = View.GONE

        // ✅ Для нового продукта: менеджер всегда может редактировать (свой УПК)
        if (currentUserRole == "Manager" && !currentUserYpkId.isNullOrEmpty()) {
            setupVisibility("Manager", currentUserYpkId)
        } else {
            setupVisibility(currentUserRole ?: "DefaultUser", null)
        }
    }

    private fun addNewProduct() {
        val productName = binding.editTextProductName.text.toString().trim()
        val productCost = binding.editTextCost.text.toString()
            .replace(" ₽", "")
            .replace(",", ".")
            .trim()
            .toDoubleOrNull()
        val productInfo = binding.editTextInfo.text.toString().trim()
        val isProduct = binding.checkBoxIsProduct.isChecked
        val address = binding.editTextAdress.text.toString().trim()

        // 🔹 Валидация полей
        if (productName.isEmpty()) {
            binding.editTextProductName.error = "Введите название продукта"
            binding.editTextProductName.requestFocus()
            return
        }
        if (productCost == null || productCost <= 0) {
            binding.editTextCost.error = "Введите корректную цену"
            binding.editTextCost.requestFocus()
            return
        }

        // ✅ ПРОВЕРКА УПК В ЗАВИСИМОСТИ ОТ РОЛИ
        val finalYpkId = when (currentUserRole) {
            "Manager" -> {
                // 👔 Менеджер: должен иметь назначенный УПК
                if (currentUserYpkId.isNullOrEmpty()) {
                    ErrorHandler.showDialog(
                        context = this,
                        title = "Ошибка",
                        message = "У вас не назначен УПК. Обратитесь к администратору."
                    )
                    return
                }
                currentUserYpkId  // ✅ Используем УПК менеджера
            }
            else -> {
                // 👑 Admin/DefaultUser: должен выбрать УПК в Spinner
                if (selectedYpkId.isNullOrEmpty()) {
                    ErrorHandler.showDialog(
                        context = this,
                        title = "Ошибка",
                        message = "Пожалуйста, выберите УПК из списка"
                    )
                    return
                }
                selectedYpkId  // ✅ Используем выбранный в Spinner
            }
        }

        // 🔹 Валидация статуса
        if (selectedStatusProductId.isNullOrEmpty()) {
            ErrorHandler.showDialog(
                context = this,
                title = "Ошибка",
                message = "Пожалуйста, выберите статус продукта"
            )
            return
        }

        // 🔹 Блокируем кнопку
        binding.buttonSave.isEnabled = false
        binding.buttonSave.text = "Добавление..."

        lifecycleScope.launch {
            try {
                // 🔹 Создаём RequestBody
                val nameBody = productName.toRequestBody("text/plain".toMediaType())
                val infoBody = productInfo.toRequestBody("text/plain".toMediaType())
                val costBody = productCost.toString().toRequestBody("text/plain".toMediaType())
                val isProductBody = isProduct.toString().toRequestBody("text/plain".toMediaType())
                val addressBody = address.toRequestBody("text/plain".toMediaType())
                val ypkIdBody = finalYpkId!!.toRequestBody("text/plain".toMediaType())
                val statusProductIdBody = selectedStatusProductId!!.toRequestBody("text/plain".toMediaType())

                // 🔹 Обработка фото
                val photoPart = selectedImageUri?.let { uri ->
                    try {
                        val inputStream = contentResolver.openInputStream(uri)
                        val tempFile = File.createTempFile("product_image", ".jpg", cacheDir)
                        tempFile.outputStream().use { output -> inputStream?.copyTo(output) }
                        val requestBody = tempFile.asRequestBody("image/jpeg".toMediaType())
                        MultipartBody.Part.createFormData("Photo", tempFile.name, requestBody)
                    } catch (e: Exception) {
                        println("❌ Ошибка обработки фото: ${e.message}")
                        null
                    }
                }

                println("\n📤 ОТПРАВКА НОВОГО ПРОДУКТА:")
                println("   ProductName: $productName")
                println("   YpkId: $finalYpkId (роль: $currentUserRole)")
                println("   StatusProductId: $selectedStatusProductId\n")

                // 🔹 Отправка на сервер
                val response = RetrofitClient.apiService.createProduct(
                    productName = nameBody,
                    productInfo = infoBody,
                    productCost = costBody,
                    isProduct = isProductBody,
                    address = addressBody,
                    ypkId = ypkIdBody,
                    statusProductId = statusProductIdBody,
                    photo = photoPart
                )

                if (response.isSuccessful) {
                    println("✅ Продукт создан успешно")
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ProductDetailActivity,
                            title = "Успех",
                            message = "✅ Продукт успешно добавлен в каталог",
                            onPositive = { finish() }
                        )
                    }
                } else {
                    val error = ErrorHandler.handleApiError(response)
                    println("❌ ОШИБКА создания: ${response.code()} - $error")
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ProductDetailActivity,
                            title = "Ошибка создания",
                            message = error
                        )
                    }
                }

            } catch (e: Exception) {
                println("❌ ИСКЛЮЧЕНИЕ в addNewProduct: ${e.message}")
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ProductDetailActivity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                binding.buttonSave.isEnabled = true
                binding.buttonSave.text = "Добавить"
            }
        }
    }

    // ==================== ✏️ РЕДАКТИРОВАНИЕ ПРОДУКТА ====================

    private fun enableEditMode() {
        if (oldProduct == null) return

        // 🔹 СКРЫВАЕМ TextView
        binding.textViewProductName.visibility = View.GONE
        binding.textViewCost.visibility = View.GONE
        binding.textViewProductInfo.visibility = View.GONE
        binding.textViewProductOrService.visibility = View.GONE
        binding.textViewAdress.visibility = View.GONE
        binding.textViewProductYpk.visibility = View.GONE
        binding.textViewProductStatus.visibility = View.GONE

        // 🔹 ПОКАЗЫВАЕМ EditText и спиннеры
        binding.editTextProductName.visibility = View.VISIBLE
        binding.editTextCost.visibility = View.VISIBLE
        binding.editTextInfo.visibility = View.VISIBLE
        binding.checkBoxIsProduct.visibility = View.VISIBLE
        binding.editTextAdress.visibility = View.VISIBLE
        binding.spinnerYpk.visibility = View.VISIBLE
        binding.spinnerStatus.visibility = View.VISIBLE

        // 🔹 Заполняем поля данными
        binding.editTextProductName.setText(oldProduct!!.productName)
        binding.editTextCost.setText(oldProduct!!.productCost.toString())
        binding.editTextInfo.setText(oldProduct!!.productInfo ?: "")
        binding.checkBoxIsProduct.isChecked = oldProduct!!.isProduct
        binding.editTextAdress.setText(oldProduct!!.adress ?: "")

        // ✅ Устанавливаем значения в спиннеры
        val ypkPosition = ypksList.indexOfFirst { it.id == oldProduct!!.ypkId }
        if (ypkPosition >= 0) {
            binding.spinnerYpk.setSelection(ypkPosition + 1)
            selectedYpkId = oldProduct!!.ypkId
        }

        if (!oldProduct!!.statusProductId.isNullOrEmpty()) {
            val statusPosition = statusProductsList.indexOfFirst { it.id == oldProduct!!.statusProductId }
            if (statusPosition >= 0) {
                binding.spinnerStatus.setSelection(statusPosition + 1)
                selectedStatusProductId = oldProduct!!.statusProductId
            }
        }

        // 🔹 Переключаем кнопки
        binding.buttonEdit.visibility = View.GONE
        binding.buttonOrder.visibility = View.GONE
        binding.buttonSave.visibility = View.VISIBLE
        binding.buttonSave.text = "Сохранить"
    }

    private fun updateProduct() {
        if (oldProduct == null) return

        val productName = binding.editTextProductName.text.toString().trim()
        val productCost = binding.editTextCost.text.toString()
            .replace(" ₽", "")
            .replace(",", ".")
            .trim()
            .toDoubleOrNull()
        val productInfo = binding.editTextInfo.text.toString().trim()
        val isProduct = binding.checkBoxIsProduct.isChecked
        val address = binding.editTextAdress.text.toString().trim()

        if (productName.isEmpty()) {
            binding.editTextProductName.error = "Введите название продукта"
            binding.editTextProductName.requestFocus()
            return
        }
        if (productCost == null || productCost <= 0) {
            binding.editTextCost.error = "Введите корректную цену"
            binding.editTextCost.requestFocus()
            return
        }
        if (selectedYpkId.isNullOrEmpty()) {
            ErrorHandler.showDialog(
                context = this,
                title = "Ошибка",
                message = "Пожалуйста, выберите УПК из списка"
            )
            return
        }
        if (selectedStatusProductId.isNullOrEmpty()) {
            ErrorHandler.showDialog(
                context = this,
                title = "Ошибка",
                message = "Пожалуйста, выберите статус продукта"
            )
            return
        }

        binding.buttonSave.isEnabled = false
        binding.buttonSave.text = "Сохранение..."

        lifecycleScope.launch {
            try {
                val idBody = oldProduct!!.id.toRequestBody("text/plain".toMediaType())
                val nameBody = productName.toRequestBody("text/plain".toMediaType())
                val infoBody = productInfo.toRequestBody("text/plain".toMediaType())
                val costBody = productCost.toString().toRequestBody("text/plain".toMediaType())
                val isProductBody = isProduct.toString().toRequestBody("text/plain".toMediaType())
                val addressBody = address.toRequestBody("text/plain".toMediaType())
                val ypkIdBody = selectedYpkId!!.toRequestBody("text/plain".toMediaType())
                val statusProductIdBody = selectedStatusProductId!!.toRequestBody("text/plain".toMediaType())

                val photoPart = selectedImageUri?.let { uri ->
                    try {
                        val inputStream = contentResolver.openInputStream(uri)
                        val tempFile = File.createTempFile("product_image", ".jpg", cacheDir)
                        tempFile.outputStream().use { output -> inputStream?.copyTo(output) }
                        val requestBody = tempFile.asRequestBody("image/jpeg".toMediaType())
                        MultipartBody.Part.createFormData("Photo", tempFile.name, requestBody)
                    } catch (e: Exception) {
                        println("❌ Ошибка обработки фото: ${e.message}")
                        null
                    }
                }

                val response = RetrofitClient.apiService.updateProduct(
                    id = idBody,
                    productName = nameBody,
                    productInfo = infoBody,
                    productCost = costBody,
                    isProduct = isProductBody,
                    adres = addressBody,
                    ypkId = ypkIdBody,
                    statusProductId = statusProductIdBody,
                    photo = photoPart
                )

                if (response.isSuccessful) {
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ProductDetailActivity,
                            title = "Успех",
                            message = "✅ Изменения сохранены",
                            onPositive = { finish() }
                        )
                    }
                } else {
                    val error = ErrorHandler.handleApiError(response)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ProductDetailActivity,
                            title = "Ошибка сохранения",
                            message = error
                        )
                    }
                }

            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ProductDetailActivity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                binding.buttonSave.isEnabled = true
                binding.buttonSave.text = "Сохранить"
            }
        }
    }

    // ==================== 🗑️ УДАЛЕНИЕ И ДРУГОЕ ====================

    private fun placeOrder() {
        try {
            val prefs = getSharedPreferences("product_prefs", 0)
            prefs.edit().apply {
                putString("selected_product_id", currentProductId)
                apply()
            }
            val intent = Intent(this@ProductDetailActivity, NewOrderActivity::class.java)
            startActivity(intent)
        } catch (e: Exception) {
            if (!isFinishing && !isDestroyed) {
                ErrorHandler.showDialog(
                    context = this@ProductDetailActivity,
                    title = "Ошибка",
                    message = "Не удалось оформить заказ"
                )
            }
        }
    }

    private fun delete() {
        AlertDialog.Builder(this)
            .setTitle("Удаление товара")
            .setMessage("Вы уверены, что хотите удалить этот товар?")
            .setPositiveButton("Удалить") { _, _ -> performDeleteUpk(currentProductId!!) }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun performDeleteUpk(selectedUpkId: String) {
        lifecycleScope.launch {
            try {
                binding.buttonDelete.isEnabled = false
                val response = RetrofitClient.apiService.deleteProductById(selectedUpkId)

                if (response.isSuccessful) {
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ProductDetailActivity,
                            title = "Удалено",
                            message = "✅ Товар успешно удалён",
                            onPositive = { finish() }
                        )
                    }
                } else {
                    val error = ErrorHandler.handleApiError(response)
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@ProductDetailActivity,
                            title = "Ошибка удаления",
                            message = error
                        )
                    }
                }
            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed) {
                    ErrorHandler.showDialog(
                        context = this@ProductDetailActivity,
                        title = "Ошибка",
                        message = ErrorHandler.handleException(e)
                    )
                }
            } finally {
                binding.buttonDelete.isEnabled = true
            }
        }
    }
}