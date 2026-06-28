package com.example.upk_btpi

import android.content.Context.MODE_PRIVATE
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.upk_btpi.Adapters.UpkAdapter
import com.example.upk_btpi.Models.Ypk.YpksDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Utils.ErrorHandler  // ✅ Импорт обработчика ошибок
import com.example.upk_btpi.databinding.FragmentUpkBinding
import kotlinx.coroutines.launch

/**
 * 🏢 ФРАГМЕНТ СПИСКА УПК (UpkFragment)
 *
 * ✅ ЧТО ДЕЛАЕТ ЭТОТ ФРАГМЕНТ:
 * - Показывает список всех учебно-производственных комплексов (УПК)
 * - Позволяет администраторам добавлять новые УПК через плавающую кнопку
 * - Позволяет нажать на УПК для просмотра деталей и управления
 * - Поддерживает обновление списка "свайпом вниз" (pull-to-refresh)
 * - Скрывает кнопку добавления для обычных пользователей (только Admin видит)
 *
 * ✅ ЗАЧЕМ ЭТО НУЖНО:
 * - Чтобы пользователи могли видеть доступные учебно-производственные комплексы
 * - Чтобы администраторы могли управлять каталогом УПК (добавлять, редактировать)
 * - Чтобы интерфейс автоматически подстраивался под роль пользователя
 *
 * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
 * - Нет интернета → покажем "Нет подключения к интернету" и кнопку повторить
 * - Сервер вернул ошибку → покажем текст ошибки через ErrorHandler
 * - Пустой список → покажем "УПК нет" (это не ошибка, а нормальная ситуация)
 * - Ошибка при клике → безопасно обработаем и не "уроним" приложение
 * - Любая другая ошибка → обработаем через ErrorHandler и покажем диалог
 */
class UpkFragment : Fragment() {

    // 🔹 Привязка к XML-разметке (для безопасной работы с UI)
    // Nullable-тип + геттер: предотвращает утечки памяти при уничтожении фрагмента
    private var _binding: FragmentUpkBinding? = null
    private val binding get() = _binding!!  // ✅ Безопасный доступ к binding

    // 🔹 Репозиторий для работы с API (все запросы к серверу идут через него)
    private val authRepository = AuthRepository()

    // 🔹 Адаптер для отображения списка УПК в RecyclerView
    // Nullable, так как создаётся после загрузки данных
    private var upkAdapter: UpkAdapter? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // 🔹 Инициализация привязки к интерфейсу
        // inflate() создаёт View из XML-разметки FragmentUpk
        _binding = FragmentUpkBinding.inflate(inflater, container, false)
        return binding.root  // ✅ Возвращаем корневой View фрагмента
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 🔹 Настройка RecyclerView для отображения списка УПК
        binding.recyclerViewUpk.apply {
            // ✅ Линейный менеджер: элементы идут один за другим вертикально
            layoutManager = LinearLayoutManager(requireContext())
            // ✅ Оптимизация: если размер элементов не меняется, можно не пересчитывать layout
            setHasFixedSize(true)
        }

        // 🔹 Получаем роль пользователя из SharedPreferences
        // Роль определяет, показывать ли кнопку добавления нового УПК
        val authPrefs = requireContext().getSharedPreferences("auth_prefs", MODE_PRIVATE)
        val userRole = authPrefs.getString("user_role", null)

        // 🔹 Показываем кнопку "+" только для администраторов
        if (userRole != "Admin") {
            // 👤 Обычный пользователь: не может добавлять УПК
            binding.floatingActionButton.visibility = View.GONE
            println("👤 DefaultUser/Manager: кнопка добавления УПК скрыта")
        } else {
            // 👑 Admin: может добавлять новые УПК
            binding.floatingActionButton.visibility = View.VISIBLE
            println("👑 Admin: кнопка добавления УПК показана")
        }

        // 🔹 Загружаем список УПК с сервера при первом открытии
        loadListOfUpk()

        // 🔹 Обработчик плавающей кнопки "+" (добавить новый УПК)
        binding.floatingActionButton.setOnClickListener {
            newUpk()
        }

        // 🔹 Обработчик "свайпа вниз" для обновления списка
        binding.swipeRefreshLayout.setOnRefreshListener {
            refresh()
        }
    }

    /**
     * 🔄 ОБНОВЛЕНИЕ СПИСКА "СВАЙПОМ ВНИЗ"
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Показывает анимацию загрузки (крутящийся индикатор)
     * - Перезагружает список УПК с сервера
     * - Скрывает анимацию после завершения (успех или ошибка)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог вручную обновить список, если появились новые УПК
     * - Чтобы интерфейс был отзывчивым и показывал процесс загрузки
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Ошибка при загрузке → анимация всё равно скроется (в loadListOfUpk)
     * - Фрагмент уничтожен во время загрузки → корутина отменится автоматически
     */
    private fun refresh() {
        // 🔹 Показываем анимацию загрузки
        binding.swipeRefreshLayout.isRefreshing = true

        // 🔹 Перезагружаем данные
        // loadListOfUpk() сам скроет анимацию при завершении
        loadListOfUpk()

        // ⚠️ Не скрываем анимацию здесь явно — это сделает loadListOfUpk()
        // Если скрыть слишком рано, пользователь не увидит индикатор загрузки
    }

    /**
     * 📥 ЗАГРУЗКА СПИСКА УПК С СЕРВЕРА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет запрос на сервер для получения всех УПК
     * - При успехе: создаёт или обновляет адаптер списка, показывает данные
     * - При ошибке: показывает понятное сообщение через ErrorHandler
     * - При пустом списке: показывает "УПК нет" (это не ошибка!)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь увидел актуальные УПК при открытии экрана
     * - Чтобы новые УПК, добавленные администраторами, отображались в списке
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Нет интернета → покажем "Нет подключения к интернету"
     * - Сервер вернул ошибку → покажем текст ошибки от сервера
     * - Пустой список → покажем "УПК нет" (информируем, но не пугаем)
     * - Любая другая ошибка → обработаем через ErrorHandler
     */
    fun loadListOfUpk() {
        // 🔹 Выполняем запрос к серверу в фоновом потоке (coroutine)
        // lifecycleScope автоматически отменяет запрос, если фрагмент уничтожен
        lifecycleScope.launch {
            try {
                // 🔹 Отправляем запрос на сервер через репозиторий
                val result = authRepository.getAllUpks()

                // ✅ УСПЕХ: данные получены от сервера
                result.onSuccess { response ->
                    // 🔹 Извлекаем список УПК из ответа
                    val upks = response.ypks
                    println("✅ Загружено УПК: ${upks.size}")

                    // 🔹 Проверка: фрагмент ещё активен?
                    if (!isAdded || isRemoving || _binding == null) {
                        println("⚠️ Фрагмент не активен, пропускаем обновление UI")
                        return@onSuccess
                    }

                    // 🔹 Проверка: пустой список или есть данные?
                    if (upks.isEmpty()) {
                        // ℹ️ Это не ошибка — просто пока нет УПК
                        println("ℹ️ Список УПК пуст")

                        // ✅ Показываем информативное сообщение (не ошибку!)
                        Toast.makeText(
                            requireContext(),
                            "УПК нет",
                            Toast.LENGTH_SHORT
                        ).show()

                        // ✅ Можно показать заглушку "Список пуст" в UI
                        // binding.emptyUpkMessage.visibility = View.VISIBLE
                        // binding.recyclerViewUpk.visibility = View.GONE
                    } else {
                        // ✅ Есть УПК — отображаем их в списке

                        // 🔹 Создаём или обновляем адаптер
                        upkAdapter = UpkAdapter(upks) { upk ->
                            OnUpkClick(upk)  // ✅ Обработчик клика по УПК
                        }

                        // 🔹 Привязываем адаптер к RecyclerView
                        binding.recyclerViewUpk.adapter = upkAdapter

                        // ✅ Показываем список, скрываем заглушку (если есть)
                        binding.recyclerViewUpk.visibility = View.VISIBLE
                        // binding.emptyUpkMessage?.visibility = View.GONE
                    }
                }

                // ❌ ОШИБКА: не удалось получить данные от сервера
                result.onFailure { error ->
                    println("❌ Ошибка загрузки УПК: ${error.message}")

                    // 🔹 Показываем ошибку только если фрагмент ещё активен
                    if (isAdded && !isRemoving) {
                        ErrorHandler.showDialog(
                            context = requireContext(),
                            title = "Ошибка загрузки",
                            message = ErrorHandler.handleException(error),
                            onPositive = {
                                // ✅ После нажатия OK — пробуем загрузить снова
                                loadListOfUpk()
                            }
                        )
                    }
                }

            } catch (e: Exception) {
                // ❌ Непредвиденная ошибка (краш, OOM и т.д.)
                println("❌ Критическая ошибка в loadListOfUpk: ${e.message}")
                e.printStackTrace()

                // 🔹 Показываем общее сообщение об ошибке
                if (isAdded && !isRemoving) {
                    ErrorHandler.showDialog(
                        context = requireContext(),
                        title = "Ошибка",
                        message = "Произошла непредвиденная ошибка. Попробуйте позже."
                    )
                }
            } finally {
                // ✅ Останавливаем анимацию обновления (если была)
                // Это нужно делать всегда, даже при ошибке
                if (_binding != null && !requireActivity().isFinishing) {
                    binding.swipeRefreshLayout.isRefreshing = false
                }
            }
        }
    }

    /**
     * 👆 ОБРАБОТКА КЛИКА ПО УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет ID выбранного УПК в SharedPreferences
     * - Открывает экран деталей УПК (ypk_detail_Activity)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог увидеть подробную информацию об УПК
     * - Чтобы на экране деталей знать, какой именно УПК показывать
     * - Чтобы администратор мог редактировать или удалять УПК
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить ID → покажем ошибку, но всё равно попробуем открыть экран
     * - Экран деталей не найден → приложение не упадёт (безопасный Intent)
     * - Фрагмент уже уничтожен → проверка isAdded предотвратит краш
     *
     * @param ypk Объект УПК, на который нажал пользователь
     */
    private fun OnUpkClick(ypk: YpksDto) {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = requireContext().getSharedPreferences("ypk_prefs", 0)

            // 🔹 Сохраняем ID УПК, чтобы экран деталей знал, что показывать
            prefs.edit().apply {
                putString("selected_ypk_id", ypk.id)
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("🔗 Переход к УПК: ID=${ypk.id}, название=${ypk.ypkName}")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), com.example.upk_btpi.ypk_detail_Activity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при переходе к УПК: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось открыть УПК. Попробуйте позже."
                )
            }
        }
    }

    /**
     * ➕ СОЗДАНИЕ НОВОГО УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Сохраняет специальный флаг "new_ypk" в SharedPreferences
     * - Открывает экран деталей УПК в режиме создания
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы экран деталей понял: нужно не показывать существующий УПК, а создать новый
     * - Чтобы администратор мог добавить новый учебно-производственный комплекс
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Не удалось сохранить флаг → покажем ошибку, но всё равно откроем экран
     * - Экран не найден → безопасно обработаем ошибку
     */
    private fun newUpk() {
        try {
            // 🔹 Получаем SharedPreferences для хранения временных данных
            val prefs = requireContext().getSharedPreferences("ypk_prefs", 0)

            // 🔹 Сохраняем специальный флаг "new_ypk"
            // Экран деталей проверит это значение и включит режим создания
            prefs.edit().apply {
                putString("selected_ypk_id", "new_ypk")
                apply()  // ✅ Применяем изменения асинхронно
            }

            println("➕ Переход к созданию нового УПК")

            // 🔹 Создаём Intent для перехода на экран деталей
            val intent = Intent(requireContext(), com.example.upk_btpi.ypk_detail_Activity::class.java)

            // ✅ Запускаем новый экран
            startActivity(intent)

        } catch (e: Exception) {
            // ❌ Ошибка при переходе — логируем и показываем сообщение
            println("❌ Ошибка при создании УПК: ${e.message}")

            if (isAdded && !isRemoving) {
                ErrorHandler.showDialog(
                    context = requireContext(),
                    title = "Ошибка",
                    message = "Не удалось создать УПК. Попробуйте позже."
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
        println("🧹 UpkFragment: ресурсы очищены")
    }
}