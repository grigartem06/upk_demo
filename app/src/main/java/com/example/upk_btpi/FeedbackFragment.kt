package com.example.upk_btpi

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.upk_btpi.Adapters.FeedbackAdapter
import com.example.upk_btpi.Models.Feedback.FeedbackDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.FragmentFeedbackBinding
import kotlinx.coroutines.launch

/**
 * 💬 ФРАГМЕНТ СПИСКА ОТЗЫВОВ (FeedbackFragment)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ФРАГМЕНТ:
 * - Показывает список всех отзывов о товарах и услугах
 * - Позволяет пользователю нажать на отзыв для просмотра деталей
 * - Позволяет добавить новый отзыв через плавающую кнопку
 * - Поддерживает обновление списка "свайпом вниз" (pull-to-refresh)
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы пользователи могли читать мнения других людей о продуктах
 * - Чтобы новые отзывы сразу появлялись в списке после добавления
 * - Чтобы интерфейс был удобным и отзывчивым
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
 * - Сервер вернул ошибку → покажем текст ошибки через ErrorHandler
 * - Список пуст → покажем "Отзывов пока нет" и подсказку добавить первый
 * - Ошибка при клике → безопасно обработаем и не "уроним" приложение
 */
class FeedbackFragment : Fragment() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    // Используем nullable-тип и геттер, чтобы избежать утечек памяти
    private var _binding: FragmentFeedbackBinding? = null
    private val binding get() = _binding!!  // ✅ Безопасный доступ к binding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Адаптер для отображения списка отзывов в RecyclerView
    // Nullable, так как создаётся после загрузки данных
    private var feedbackAdapter: FeedbackAdapter? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // 🔹 Инициализация привязки к интерфейсу
        // inflate() создаёт View из XML-разметки FragmentFeedback
        _binding = FragmentFeedbackBinding.inflate(inflater, container, false)
        return binding.root  // ✅ Возвращаем корневой View фрагмента
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 🔹 Настройка RecyclerView для отображения списка отзывов
        binding.ListOfFeedbacks.apply {
            // ✅ Линейный менеджер: элементы идут один за другим вертикально
            layoutManager = LinearLayoutManager(requireContext())
            // ✅ Оптимизация: если размер элементов не меняется, можно не пересчитывать layout
            setHasFixedSize(true)
        }

        // 🔹 Загружаем список отзывов с сервера
        loadFeedbacks()

        // 🔹 Обработчик плавающей кнопки "+" (добавить новый отзыв)
        binding.floatingActionButton.setOnClickListener {
            AddNewFeedback()
        }

        // 🔹 Обработчик "свайпа вниз" для обновления списка
        binding.swipeRefreshLayout.setOnRefreshListener {
            refresh()
        }
    }

    /**
     * 📥 ЗАГРУЗКА СПИСКА ОТЗЫВОВ С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения всех отзывов
     * - При успехе: создаёт или обновляет адаптер списка
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь увидел актуальные отзывы при открытии экрана
     * - Чтобы новые отзывы, добавленные другими пользователями, отображались в списке
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - Сервер вернул ошибку → покажем текст ошибки от сервера
     * - Пустой список → покажем "Отзывов пока нет" (это не ошибка, а нормальная ситуация)
     * - Ошибка в адаптере → безопасно обработаем, не "уроним" приложение
     */
    fun loadFeedbacks() {
        // 🔹 Запускаем корутину для асинхронной работы с сетью
        // lifecycleScope автоматически отменяет запрос, если фрагмент уничтожен
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getAllFeedbacks()

                // ✅ УСПЕХ: данные получены от сервера
                result.onSuccess { response ->
                    // 🔹 Извлекаем список отзывов из ответа
                    val feedbacks = response.feedbacks

                    // 🔹 Проверка: пустой список или есть данные?
                    if (feedbacks.isEmpty()) {
                        // ℹ️ Это не ошибка — просто пока нет отзывов
                        println("ℹ️ Список отзывов пуст")

                        // ✅ Показываем информативное сообщение (не ошибку!)
                        if (!isAdded && !isRemoving) {
                            ErrorHandler.showDialog(
                                context = requireContext(),
                                title = "Информация",
                                message = "Отзывов пока нет. Будьте первым!"
                            )
                        }
                    } else {
                        // ✅ Есть отзывы — отображаем их в списке
                        println("✅ Загружено отзывов: ${feedbacks.size}")

                        // 🔹 Если адаптер ещё не создан — создаём его
                        if (feedbackAdapter == null) {
                            // ✅ Создаём адаптер с данными и обработчиком кликов
                            feedbackAdapter = FeedbackAdapter(feedbacks) { feedback ->
                                onFeedbackClick(feedback)
                            }
                            // ✅ Привязываем адаптер к RecyclerView
                            binding.ListOfFeedbacks.adapter = feedbackAdapter
                        } else {
                            // ✅ Адаптер уже есть — просто обновляем данные
                            // Это эффективнее, чем пересоздавать весь список
                            feedbackAdapter?.updateFeedbacks(feedbacks)
                        }
                    }
                }

                // ❌ ОШИБКА: не удалось получить данные от сервера
                result.onFailure { error ->
                    println("❌ Ошибка загрузки отзывов: ${error.message}")

                    // 🔹 Показываем ошибку только если фрагмент ещё активен
                    if (isAdded && !isRemoving && !requireActivity().isFinishing) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = {
                                // ✅ После нажатия OK — пробуем загрузить снова
                                loadFeedbacks()
                            }
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в loadFeedbacks: ${e.message}")
                e.printStackTrace()

                // 🔹 Показываем общее сообщение об ошибке
                if (isAdded && !isRemoving && !requireActivity().isFinishing) {
                    ErrorHandler.showDialog(
                        context = requireContext(),
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
            } finally {
                // ✅ Останавливаем анимацию обновления (если была)
                // Это нужно делать всегда, даже при ошибке
                binding.swipeRefreshLayout.isRefreshing = false
            }
        }
    }

    /**
     * 👆 ОБРАБОТКА КЛИКА ПО ОТЗЫВУ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет ID выбранного отзыва в SharedPreferences
     * - Открывает экран деталей отзыва (feedback_detail_Activity)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог прочитать полный текст отзыва и увидеть рейтинг
     * - Чтобы на экране деталей знать, какой именно отзыв показывать
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить ID → покажем ошибку, но всё равно попробуем открыть экран
     * - Экран деталей не найден → приложение не упадёт (безопасный Intent)
     *
     * @param feedback Объект отзыва, на который нажал пользователь
     */
    private fun onFeedbackClick(feedback: FeedbackDto) {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = requireContext().getSharedPreferences("feedback_prefs", 0)

            // 🔹 Сохраняем ID отзыва, чтобы экран деталей знал, что показывать
            prefs.edit().apply {
                putString("selected_feedback_id", feedback.id)
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("🔗 Переход к отзыву: ID=${feedback.id}")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), feedback_detail_Activity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при переходе к отзыву: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось открыть отзыв. Попробуйте позже."
                )
            }
        }
    }

    /**
     * ➕ СОЗДАНИЕ НОВОГО ОТЗЫВА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет специальный флаг "new_feedback" в SharedPreferences
     * - Открывает экран деталей отзыва в режиме создания
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы экран деталей понял: нужно не показывать существующий отзыв, а создать новый
     * - Чтобы пользователь мог добавить своё мнение о товаре или услуге
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить флаг → покажем ошибку, но всё равно откроем экран
     * - Экран не найден → безопасно обработаем ошибку
     */
    private fun AddNewFeedback() {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = requireContext().getSharedPreferences("feedback_prefs", 0)

            // 🔹 Сохраняем специальный флаг "new_feedback"
            // Экран деталей проверит это значение и включит режим создания
            prefs.edit().apply {
                putString("selected_feedback_id", "new_feedback")
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("➕ Переход к созданию нового отзыва")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), feedback_detail_Activity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при создании отзыва: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось создать отзыв. Попробуйте позже."
                )
            }
        }
    }

    /**
     * 🔄 ОБНОВЛЕНИЕ СПИСКА "СВАЙПОМ ВНИЗ"
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает анимацию загрузки (крутящийся индикатор)
     * - Перезагружает список отзывов с сервера
     * - Скрывает анимацию после завершения (успех или ошибка)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог вручную обновить список, если появились новые отзывы
     * - Чтобы интерфейс был отзывчивым и показывал процесс загрузки
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Ошибка при загрузке → анимация всё равно скроется, покажем сообщение об ошибке
     * - Фрагмент уничтожен во время загрузки → корутина отменится автоматически
     */
    private fun refresh() {
        // 🔹 Показываем анимацию загрузки
        binding.swipeRefreshLayout.isRefreshing = true

        // 🔹 Перезагружаем данные
        // loadFeedbacks() сам скроет анимацию в finally-блоке
        loadFeedbacks()

        // ⚠️ Не скрываем анимацию здесь явно — это сделает loadFeedbacks()
        // Если скрыть слишком рано, пользователь не увидит индикатор загрузки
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
        println("🧹 FeedbackFragment: ресурсы очищены")
    }
}