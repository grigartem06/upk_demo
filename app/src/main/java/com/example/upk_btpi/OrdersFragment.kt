package com.example.upk_btpi

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.upk_btpi.Adapters.OrderADapter
import com.example.upk_btpi.Models.Order.OrderDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.FragmentOrdersBinding
import kotlinx.coroutines.launch

/**
 * 📋 ФРАГМЕНТ СПИСКА ЗАКАЗОВ (OrdersFragment)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ФРАГМЕНТ:
 * - Показывает список заказов, доступных текущему пользователю
 * - Для Admin: показывает все заказы в системе
 * - Для Manager: показывает только назначенные ему заказы
 * - Для DefaultUser: показывает только его личные заказы
 * - Позволяет нажать на заказ для просмотра деталей
 * - Показывает сообщение "Заказов нет", если список пуст
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы пользователи видели свои заказы и их статус
 * - Чтобы менеджеры и администраторы могли управлять заказами
 * - Чтобы интерфейс автоматически подстраивался под роль пользователя
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Роль не определена → покажем "Ошибка входа" и предложим войти заново
 * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
 * - Сервер вернул ошибку → покажем текст ошибки через ErrorHandler
 * - Пустой список → покажем "Заказов нет" (это не ошибка, а нормальная ситуация)
 * - Ошибка при клике → безопасно обработаем и не "уроним" приложение
 */
class OrdersFragment : Fragment() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    // Nullable-тип + геттер: предотвращает утечки памяти при уничтожении фрагмента
    private var _binding: FragmentOrdersBinding? = null
    private val binding get() = _binding!!  // ✅ Безопасный доступ к binding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Адаптер для отображения списка заказов в RecyclerView
    // Nullable, так как создаётся после загрузки данных
    private var orderAdapter: OrderADapter? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        // 🔹 Инициализация привязки к интерфейсу
        // inflate() создаёт View из XML-разметки FragmentOrders
        _binding = FragmentOrdersBinding.inflate(inflater, container, false)
        return binding.root  // ✅ Возвращаем корневой View фрагмента
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 🔹 Получаем роль пользователя из SharedPreferences
        // Роль определяет, какие заказы показывать (все / только мои / только назначенные)
        val authPrefs = requireContext().getSharedPreferences("auth_prefs", 0)
        val role = authPrefs.getString("user_role", null)

        // 🔹 Настройка RecyclerView для отображения списка заказов
        binding.ListOfOrders.apply {
            // ✅ Линейный менеджер: элементы идут один за другим вертикально
            layoutManager = LinearLayoutManager(requireContext())
            // ✅ Оптимизация: если размер элементов не меняется, можно не пересчитывать layout
            setHasFixedSize(true)
        }

        // 🔹 Проверка: определена ли роль пользователя
        if (role.isNullOrEmpty()) {
            println("⚠️ Роль пользователя не определена")

            // ✅ Показываем ошибку и предлагаем войти заново
            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка входа",
                    message = "Пожалуйста, войдите в систему заново",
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

        // 🔹 Загружаем список заказов с сервера с учётом роли пользователя
        loadOrders(role)
    }

    /**
     * 📥 ЗАГРУЗКА СПИСКА ЗАКАЗОВ С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения заказов с учётом роли пользователя
     * - При успехе: создаёт или обновляет адаптер списка, показывает данные
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     * - При пустом списке: показывает сообщение "Заказов нет"
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь увидел актуальные заказы при открытии экрана
     * - Чтобы новые заказы, созданные другими пользователями, отображались в списке
     * - Чтобы каждый пользователь видел только те заказы, которые ему разрешено видеть
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
     * - Недостаточно прав → покажем "Доступ запрещён"
     * - Сервер вернул ошибку → покажем текст ошибки от сервера
     * - Пустой список → покажем "Заказов нет" (это не ошибка, а нормальная ситуация)
     * - Любая другая ошибка → обработаем через ErrorHandler
     *
     * @param role Роль пользователя: "Admin", "Manager" или "DefaultUser"
     */
    fun loadOrders(role: String) {
        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        // lifecycleScope автоматически отменяет запрос, если фрагмент уничтожен
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                // AuthRepository сам выберет нужный эндпоинт в зависимости от роли
                val result = authRepository.getOrdersForRoles(role)

                // ✅ УСПЕХ: данные получены от сервера
                result.onSuccess { response ->
                    // 🔹 Извлекаем список заказов из ответа
                    val orders = response.orders
                    println("✅ Загружено заказов: ${orders.size} (роль: $role)")

                    // 🔹 Проверка: фрагмент ещё активен и binding существует?
                    val binding = _binding ?: return@onSuccess

                    // 🔹 Проверка: пустой список или есть данные?
                    if (orders.isEmpty()) {
                        // ℹ️ Это не ошибка — просто пока нет заказов для этой роли
                        println("ℹ️ Список заказов пуст для роли: $role")

                        // ✅ Показываем сообщение "Заказов нет"
                        binding.ListOfOrders.visibility = View.GONE
                        binding.emptyOrdersMessage.visibility = View.VISIBLE
                        binding.emptyOrdersMessage.text = "Заказов нет"
                    } else {
                        // ✅ Есть заказы — отображаем их в списке

                        // 🔹 Показываем RecyclerView, скрываем сообщение "нет заказов"
                        binding.ListOfOrders.visibility = View.VISIBLE
                        binding.emptyOrdersMessage.visibility = View.GONE

                        // 🔹 Если адаптер ещё не создан — создаём его
                        if (orderAdapter == null) {
                            // ✅ Создаём адаптер с данными и обработчиком кликов
                            orderAdapter = OrderADapter(orders) { order ->
                                onOrderClick(order)
                            }
                            // ✅ Привязываем адаптер к RecyclerView
                            binding.ListOfOrders.adapter = orderAdapter
                        } else {
                            // ✅ Адаптер уже есть — просто обновляем данные
                            // Это эффективнее, чем пересоздавать весь список
                            orderAdapter?.updateOrders(orders)
                        }
                    }
                }

                // ❌ ОШИБКА: не удалось получить данные от сервера
                result.onFailure { error ->
                    println("❌ Ошибка загрузки заказов: ${error.message}")

                    // 🔹 Показываем ошибку только если фрагмент ещё активен
                    if (isAdded && !isRemoving) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = {
                                // ✅ После нажатия OK — пробуем загрузить снова
                                loadOrders(role)
                            }
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в loadOrders: ${e.message}")
                e.printStackTrace()

                // 🔹 Показываем общее сообщение об ошибке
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
     * 👆 ОБРАБОТКА КЛИКА ПО ЗАКАЗУ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет ID выбранного заказа в SharedPreferences
     * - Открывает экран деталей заказа (order_detail_Activity)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог прочитать полную информацию о заказе
     * - Чтобы на экране деталей знать, какой именно заказ показывать
     * - Чтобы менеджер/админ мог изменить статус или комментарий заказа
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить ID → покажем ошибку, но всё равно попробуем открыть экран
     * - Экран деталей не найден → приложение не упадёт (безопасный Intent)
     * - Фрагмент уже уничтожен → проверка isAdded предотвратит краш
     *
     * @param order Объект заказа, на который нажал пользователь
     */
    private fun onOrderClick(order: OrderDto) {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = requireContext().getSharedPreferences("order_prefs", 0)

            // 🔹 Сохраняем ID заказа, чтобы экран деталей знал, что показывать
            prefs.edit().apply {
                putString("selected_orderId", order.id)
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("🔗 Переход к заказу: ID=${order.id}, товар=${order.productDto?.productName}")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), com.example.upk_btpi.order_detail_Activity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при переходе к заказу: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось открыть заказ. Попробуйте позже."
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
        println("🧹 OrdersFragment: ресурсы очищены")
    }
}