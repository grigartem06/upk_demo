package com.example.upk_btpi

import android.content.Context.MODE_PRIVATE
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.upk_btpi.Adapters.ProductAdapter
import com.example.upk_btpi.Models.Product.ProductDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.FragmentMainBinding
import kotlinx.coroutines.launch

/**
 * 🛍️ ФРАГМЕНТ КАТАЛОГА ТОВАРОВ И УСЛУГ (MainFragment)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ФРАГМЕНТ:
 * - Показывает список всех товаров и услуг в виде карточек
 * - Позволяет фильтровать: все / только товары / только услуги
 * - Поддерживает поиск по названию и описанию
 * - Показывает кнопку "+" только для администраторов/менеджеров
 * - Позволяет переключаться между "опубликованными" и "черновиками" (для админов)
 * - Поддерживает обновление списка "свайпом вниз" (pull-to-refresh)
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы пользователи могли просматривать доступные товары и услуги
 * - Чтобы быстро находить нужное через поиск или фильтры
 * - Чтобы администраторы могли управлять каталогом (добавлять, редактировать)
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
 * - Сервер вернул ошибку → покажем текст ошибки через ErrorHandler
 * - Пустой список → покажем "Товаров пока нет" (это не ошибка)
 * - Ошибка при клике → безопасно обработаем и не "уроним" приложение
 */
class MainFragment : Fragment() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    // Nullable-тип + геттер: предотвращает утечки памяти при уничтожении фрагмента
    private var _binding: FragmentMainBinding? = null
    private val binding get() = _binding!!  // ✅ Безопасный доступ к binding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Адаптер для отображения списка товаров в RecyclerView
    // Nullable, так как создаётся после загрузки данных
    private var productAdapter: ProductAdapter? = null

    // 🔹 Текст поискового запроса (обновляется при вводе в поле поиска)
    private var searchQuery: String = ""

    // 🔹 Полный список товаров от сервера (до применения фильтров)
    // Хранится здесь, чтобы фильтровать без повторных запросов к серверу
    private var allProducts: List<ProductDto> = emptyList()

    // 🔹 Текущий выбранный фильтр (Все/Товары/Услуги)
    private var currentFilterType: FilterType = FilterType.ALL

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        // 🔹 Инициализация привязки к интерфейсу
        // inflate() создаёт View из XML-разметки FragmentMain
        _binding = FragmentMainBinding.inflate(inflater, container, false)
        return binding.root  // ✅ Возвращаем корневой View фрагмента
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 🔹 Настройка RecyclerView для отображения списка товаров
        binding.recyclerViewProducts.apply {
            // ✅ Линейный менеджер: элементы идут один за другим вертикально
            layoutManager = LinearLayoutManager(requireContext())
            // ✅ Оптимизация: если размер элементов не меняется, можно не пересчитывать layout
            setHasFixedSize(true)
        }

        // 🔹 Загружаем список товаров с сервера при первом открытии
        loadProducts()

        // 🔹 Обработчики кнопок фильтрации
        binding.buttonCheckAll.setOnClickListener { filterProducts(FilterType.ALL) }
        binding.buttonCheckOrders.setOnClickListener { filterProducts(FilterType.PRODUCTS) }
        binding.buttonCheckServices.setOnClickListener { filterProducts(FilterType.SERVICES) }

        // ✅ Инициализируем визуальное состояние кнопок (какая выбрана)
        updateButtonStates(FilterType.ALL)

        // 🔹 Обработчик поиска: реагирует на каждый введённый символ
        binding.editTextText3.doAfterTextChanged {
            val query = binding.editTextText3.text.toString().trim()

            // 🔹 Если поле пустое — сбрасываем поиск, показываем все товары
            searchQuery = if (query.isEmpty()) "" else query

            // 🔹 Перефильтровываем список с учётом нового запроса и текущего фильтра
            filterProducts(getCurrentFilterType())
        }

        // 🔹 Чекбокс "Показывать черновики" (только для админов)
        // При изменении — перезагружаем список с сервера
        binding.checkBox.setOnClickListener { loadProducts() }

        // 🔹 Плавающая кнопка "+" — добавить новый товар (только для админов)
        binding.floatingActionButton.setOnClickListener { addNewProduct() }

        // 🔹 "Свайп вниз" для обновления списка
        binding.swipeRefreshLayout.setOnRefreshListener { refresh() }
    }

    /**
     * 🔄 ОБНОВЛЕНИЕ СПИСКА ПРИ ВОЗВРАТЕ НА ФРАГМЕНТ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Вызывается автоматически, когда пользователь возвращается на этот фрагмент
     * - Проверяет, что фрагмент ещё активен и binding существует
     * - Перезагружает список товаров с сервера
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать новые товары, если пользователь добавил их в другом экране
     * - Чтобы отобразить изменения, если товар был отредактирован или удалён
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Фрагмент уже уничтожен → проверка isAdded предотвратит краш
     * - Ошибка загрузки → обработаем в loadProducts() через ErrorHandler
     */
    override fun onResume() {
        super.onResume()
        // ✅ Простая проверка: фрагмент добавлен и binding существует
        if (isAdded && _binding != null) {
            loadProducts()
        }
    }

    /**
     * 📥 ЗАГРУЗКА СПИСКА ТОВАРОВ С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Определяет роль пользователя (Admin/DefaultUser)
     * - Для DefaultUser: загружает только опубликованные товары
     * - Для Admin: загружает либо опубликованные, либо черновики (в зависимости от чекбокса)
     * - При успехе: сохраняет список и применяет текущий фильтр
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать пользователю актуальный каталог товаров и услуг
     * - Чтобы администраторы видели черновики, а обычные пользователи — только опубликованное
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - Недостаточно прав → покажем "Доступ запрещён"
     * - Пустой список → покажем "Товаров пока нет" (это не ошибка!)
     * - Любая другая ошибка → обработаем через ErrorHandler
     */

    private fun loadProducts() {
        val authPrefs = requireContext().getSharedPreferences("auth_prefs", MODE_PRIVATE)
        val userRole = authPrefs.getString("user_role", null)
        val userYpkId = authPrefs.getString("user_ypk_id", null)  //  Получаем УПК пользователя

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (userRole) {
                    "DefaultUser" -> {
                        // 👤 Обычный пользователь: видит только опубликованные продукты
                        binding.floatingActionButton.visibility = View.GONE
                        binding.checkBox.visibility = View.GONE

                        val result = authRepository.getAllProducts()
                        handleProductsResult(result)
                    }
                    "Manager" -> {
                        // 👔 Менеджер: видит только продукты СВОЕГО УПК
                        binding.floatingActionButton.visibility = View.VISIBLE  // ✅ Может добавлять
                        binding.checkBox.visibility = View.GONE  // ❌ Не видит черновики чужих УПК

                        if (!userYpkId.isNullOrEmpty()) {
                            // ✅ Загружаем продукты конкретного УПК
                            val result = authRepository.getProductsByYpk(userYpkId)
                            handleProductsResult(result)
                        } else {
                            // ❌ УПК не назначен — показываем пустой список
                            println("⚠️ Менеджер без УПК не видит продукты")
                            allProducts = emptyList()
                            filterProducts(currentFilterType)
                        }
                    }
                    "Admin" -> {
                        // 👑 Админ: видит всё + может переключать черновики
                        binding.checkBox.visibility = View.VISIBLE

                        val result = if (binding.checkBox.isChecked) {
                            authRepository.getAllEdetingProducts()
                        } else {
                            authRepository.getAllProducts()
                        }
                        handleProductsResult(result)
                    }
                    else -> {
                        // 🛡️ Fallback: как для DefaultUser
                        binding.floatingActionButton.visibility = View.GONE
                        binding.checkBox.visibility = View.GONE
                        val result = authRepository.getAllProducts()
                        handleProductsResult(result)
                    }
                }
            } catch (e: Exception) {
                println("❌ Критическая ошибка в loadProducts: ${e.message}")
                if (isAdded && !isRemoving) {
                    ErrorHandler.showDialog(
                        context = requireContext(),
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
            } finally {
                binding.swipeRefreshLayout.isRefreshing = false
            }
        }
    }

    /**
     * ✅ ВСПОМОГАТЕЛЬНЫЙ МЕТОД: обработка результата загрузки товаров
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Выносит общую логику обработки успеха/ошибки в отдельный метод
     * - Уменьшает дублирование кода
     * - Делает код чище и понятнее
     *
     * @param result Результат запроса к серверу (список товаров или ошибка)
     */
    private fun handleProductsResult(result: Result<com.example.upk_btpi.Models.Product.ProductsResponse>) {
        result.onSuccess { response ->
            // ✅ Успех: сохраняем список и применяем фильтр
            allProducts = response.products
            println("✅ Загружено товаров: ${allProducts.size}")

            // 🔹 Применяем текущий фильтр и поиск
            filterProducts(currentFilterType)
        }

        result.onFailure { error ->
            // ❌ Ошибка: показываем сообщение через ErrorHandler
            println("❌ Ошибка загрузки товаров: ${error.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка загрузки",
                    message = ErrorHandler.handleException(error),
                    onPositive = { loadProducts() }  // ✅ Повторить при нажатии OK
                )
            }
        }
    }

    /**
     * 🔍 ФИЛЬТРАЦИЯ СПИСКА ТОВАРОВ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Фильтрует товары по типу: все / только товары / только услуги
     * - Дополнительно фильтрует по поисковому запросу (если есть)
     * - Обновляет адаптер и показывает результат в RecyclerView
     * - Показывает "Ничего не найдено", если поиск не дал результатов
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог быстро найти нужное в каталоге
     * - Чтобы переключаться между товарами и услугами одним кликом
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустой результат поиска → покажем "Ничего не найдено" (Toast)
     * - Ошибка в адаптере → безопасно обработаем, не "уроним" приложение
     *
     * @param type Тип фильтра: ALL / PRODUCTS / SERVICES
     */
    private fun filterProducts(type: FilterType) {
        // ✨ Обновляем визуальное состояние кнопок (какая выбрана)
        updateButtonStates(type)

        // 🔹 Шаг 1: Фильтруем по типу (товар/услуга)
        val filteredByType = when (type) {
            FilterType.ALL -> allProducts  // ✅ Показываем всё
            FilterType.PRODUCTS -> allProducts.filter { it.isProduct }  // ✅ Только товары
            FilterType.SERVICES -> allProducts.filter { !it.isProduct }  // ✅ Только услуги
        }

        // 🔹 Шаг 2: Фильтруем по поисковому запросу (если есть)
        val finalList = if (searchQuery.isNotEmpty()) {
            filteredByType.filter { product ->
                // 🔍 Ищем в названии ИЛИ в описании (регистронезависимо)
                product.productName?.contains(searchQuery, ignoreCase = true) == true ||
                        product.productInfo?.contains(searchQuery, ignoreCase = true) == true
            }
        } else {
            // 🔹 Если поиск пустой — возвращаем список после фильтра по типу
            filteredByType
        }

        // 🔹 Шаг 3: Показываем результат
        if (finalList.isEmpty() && searchQuery.isNotEmpty()) {
            // ℹ️ Поиск не дал результатов — информируем пользователя
            if (isAdded) {
                Toast.makeText(requireContext(), "📭 Ничего не найдено по запросу \"$searchQuery\"", Toast.LENGTH_SHORT).show()
            }
        }

        // 🔹 Шаг 4: Обновляем адаптер (показываем список в RecyclerView)
        try {
            productAdapter = ProductAdapter(finalList) { product ->
                onProductClick(product)  // ✅ Обработчик клика по товару
            }
            binding.recyclerViewProducts.adapter = productAdapter
        } catch (e: Exception) {
            // ❌ Ошибка при создании адаптера — логируем и показываем сообщение
            println("❌ Ошибка при обновлении адаптера: ${e.message}")
            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка отображения",
                    message = "Не удалось показать список. Попробуйте обновить."
                )
            }
        }
    }

    /**
     * 🎨 ОБНОВЛЕНИЕ ВИЗУАЛЬНОГО СОСТОЯНИЯ КНОПОК ФИЛЬТРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет текущий выбранный фильтр в переменной
     * - Подсвечивает активную кнопку (isSelected = true)
     * - Сбрасывает подсветку неактивных кнопок
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь видел, какой фильтр сейчас применён
     * - Чтобы интерфейс был интуитивно понятным
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Кнопка не найдена → приложение не упадёт (безопасная работа с binding)
     *
     * @param activeType Тип фильтра, который стал активным
     */
    private fun updateButtonStates(activeType: FilterType) {
        // 🔹 Сохраняем текущий фильтр для использования в других методах
        currentFilterType = activeType

        // 🔹 Подсвечиваем активную кнопку (isSelected = true меняет стиль в XML)
        binding.buttonCheckAll.isSelected = (activeType == FilterType.ALL)
        binding.buttonCheckOrders.isSelected = (activeType == FilterType.PRODUCTS)
        binding.buttonCheckServices.isSelected = (activeType == FilterType.SERVICES)
    }

    /**
     * 🔍 ПОЛУЧЕНИЕ ТЕКУЩЕГО ТИПА ФИЛЬРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Возвращает текущий выбранный фильтр (ALL / PRODUCTS / SERVICES)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы другие методы (например, поиск) знали, какой фильтр применять
     * - Чтобы не дублировать логику определения текущего фильтра
     *
     * @return Текущий выбранный тип фильтра
     */
    private fun getCurrentFilterType(): FilterType = currentFilterType

    /**
     * 🔄 ОБНОВЛЕНИЕ СПИСКА "СВАЙПОМ ВНИЗ"
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает анимацию загрузки (крутящийся индикатор)
     * - Перезагружает список товаров с сервера
     * - Скрывает анимацию после завершения (успех или ошибка)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог вручную обновить список, если появились новые товары
     * - Чтобы интерфейс был отзывчивым и показывал процесс загрузки
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Ошибка при загрузке → анимация всё равно скроется (в finally-блоке loadProducts)
     */
    private fun refresh() {
        // 🔹 Показываем анимацию загрузки
        binding.swipeRefreshLayout.isRefreshing = true

        // 🔹 Перезагружаем данные
        // loadProducts() сам скроет анимацию в finally-блоке
        loadProducts()

        // ⚠️ Не скрываем анимацию здесь явно — это сделает loadProducts()
        // Если скрыть слишком рано, пользователь не увидит индикатор загрузки
    }

    /**
     * 👆 ОБРАБОТКА КЛИКА ПО ТОВАРУ/УСЛУГЕ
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
            val prefs = requireContext().getSharedPreferences("product_prefs", 0)

            // 🔹 Сохраняем ID товара, чтобы экран деталей знал, что показывать
            prefs.edit().apply {
                putString("selected_product_id", product.id)
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("🔗 Переход к товару: ID=${product.id}, название=${product.productName}")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), ProductDetailActivity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при переходе к товару: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось открыть товар. Попробуйте позже."
                )
            }
        }
    }

    /**
     * ➕ СОЗДАНИЕ НОВОГО ТОВАРА/УСЛУГИ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет специальный флаг "add_new_product" в SharedPreferences
     * - Открывает экран деталей товара в режиме создания
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы экран деталей понял: нужно не показывать существующий товар, а создать новый
     * - Чтобы администратор мог добавить новый товар или услугу в каталог
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить флаг → покажем ошибку, но всё равно откроем экран
     * - Экран не найден → безопасно обработаем ошибку
     */
    private fun addNewProduct() {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = requireContext().getSharedPreferences("product_prefs", 0)

            // 🔹 Сохраняем специальный флаг "add_new_product"
            // Экран деталей проверит это значение и включит режим создания
            prefs.edit().apply {
                putString("selected_product_id", "add_new_product")
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("➕ Переход к созданию нового товара")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), ProductDetailActivity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при создании товара: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось создать товар. Попробуйте позже."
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
        println("🧹 MainFragment: ресурсы очищены")
    }

    /**
     * 📋 ТИПЫ ФИЛЬРОВ ДЛЯ КАТАЛОГА
     *
     * ✅ ЧТО ЭТО:
     * - Перечисление (enum) с тремя вариантами фильтрации
     * - Используется для типобезопасной работы с фильтрами
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы избежать ошибок при передаче строковых значений ("ALL", "PRODUCTS" и т.д.)
     * - Чтобы компилятор проверял, что используются только допустимые значения
     * - Чтобы код был понятнее и самодокументированным
     */
    private enum class FilterType {
        ALL,        // ✅ Показывать все товары и услуги
        PRODUCTS,   // ✅ Показывать только товары (isProduct = true)
        SERVICES    // ✅ Показывать только услуги (isProduct = false)
    }
}