package com.example.upk_btpi.Retrofit

import android.content.Context
import android.net.Uri
import com.example.upk_btpi.Models.Auth.AuthResponse
import com.example.upk_btpi.Models.Feedback.FeedbackDto
import com.example.upk_btpi.Models.Feedback.FeedbackResponse
import com.example.upk_btpi.Models.LoginDto
import com.example.upk_btpi.Models.Order.CreateOrderDto
import com.example.upk_btpi.Models.Order.OrderDto
import com.example.upk_btpi.Models.Order.OrdersResponse
import com.example.upk_btpi.Models.Product.ProductDto
import com.example.upk_btpi.Models.Product.ProductsResponse
import com.example.upk_btpi.Models.RegistrationDto
import com.example.upk_btpi.Models.StatusProduct.StatusProductResponse
import com.example.upk_btpi.Models.User.UserDto
import com.example.upk_btpi.Models.User.UserResponse
import com.example.upk_btpi.Models.Ypk.CreateYpkDto
import com.example.upk_btpi.Models.Ypk.YpkResponse
import com.example.upk_btpi.Models.Ypk.YpksDto
import com.example.upk_btpi.Utils.ErrorHandler
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException

/**
 * 🔐 РЕПОЗИТОРИЙ ДЛЯ РАБОТЫ С API
 *
 * Этот класс — "посредник" между приложением и сервером.
 * Все запросы к серверу (вход, регистрация, получение товаров и т.д.)
 * проходят через методы этого класса.
 *
 * ✅ Что он делает:
 * - Отправляет данные на сервер
 * - Получает ответы от сервера
 * - Обрабатывает ошибки (сеть, сервер, данные)
 * - Возвращает результат в удобном формате (Result<>)
 *
 * ✅ Зачем это нужно:
 * - Чтобы экраны (Activity/Fragment) не знали деталей работы с сетью
 * - Чтобы ошибки обрабатывались в одном месте, а не в каждом экране
 * - Чтобы код был чище и проще для поддержки
 */
class AuthRepository {

    // ==================== 🔐 АВТОРИЗАЦИЯ ====================

    /**
     * 📝 РЕГИСТРАЦИЯ НОВОГО ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет на сервер ФИО, телефон и пароль нового пользователя
     * - Получает от сервера токены доступа (если всё успешно)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы новый пользователь мог создать аккаунт в системе
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Если нет интернета → покажем "Нет соединения с сервером"
     * - Если сервер вернул ошибку → покажем текст ошибки от сервера
     * - Если неизвестная ошибка → запишем в лог и покажем общее сообщение
     *
     * @param fullName ФИО пользователя
     * @param phoneNumber Номер телефона (в формате +7...)
     * @param password Пароль (минимум 6 символов)
     * @return Result с данными ответа или ошибкой
     */
    suspend fun register(
        fullName: String,
        phoneNumber: String,
        password: String
    ): Result<AuthResponse> {
        return try {
            // 🔹 Создаём объект с данными для отправки
            val request = RegistrationDto(fullName, phoneNumber, password)

            // 🔹 Отправляем запрос на сервер
            val response = RetrofitClient.apiService.register(request)

            // 🔹 Проверяем ответ сервера
            if (response.isSuccessful) {
                // ✅ Успех: сервер вернул данные
                val body = response.body()
                if (body != null) {
                    Result.success(body)  // Возвращаем успешный результат
                } else {
                    // ⚠️ Странная ситуация: код 200, но тело пустое
                    Result.success(AuthResponse(null, null))
                }
            } else {
                // ❌ Сервер вернул ошибку (4xx, 5xx)

                // 🔹 Читаем текст ошибки от сервера
                val errorBody = try {
                    response.errorBody()?.string()
                } catch (e: Exception) {
                    "Не удалось прочитать ошибку"
                }

                // 🔹 Логируем для разработчика (видно в Logcat)
                println("❌ ОШИБКА СЕРВЕРА:")
                println("   Код: ${response.code()}")
                println("   Тело ошибки: $errorBody")

                // 🔹 Возвращаем ошибку с понятным сообщением
                Result.failure(Exception("Ошибка ${response.code()}: $errorBody"))
            }

        } catch (e: IOException) {
            // ❌ Ошибка сети: нет интернета, таймаут, сервер недоступен
            println("❌ ОШИБКА СЕТИ:")
            println("   ${e.message}")
            e.printStackTrace()

            // 🔹 Возвращаем ошибку с понятным сообщением для пользователя
            Result.failure(Exception(ErrorHandler.handleException(e)))

        } catch (e: Exception) {
            // ❌ Любая другая непредвиденная ошибка
            println("❌ НЕИЗВЕСТНАЯ ОШИБКА:")
            println("   ${e.message}")
            e.printStackTrace()

            // 🔹 Возвращаем общее сообщение об ошибке
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 🔑 ВХОД В СИСТЕМУ (ЛОГИН)
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет телефон и пароль на сервер для проверки
     * - Получает токены доступа, если данные верные
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог войти в свой аккаунт
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Неверный пароль/телефон → "Неверный номер телефона или пароль"
     * - Нет интернета → "Нет соединения с сервером"
     * - Сервер упал → "Ошибка сервера. Попробуйте позже."
     */
    // 📁 AuthRepository.kt — метод login()
    suspend fun login(phoneNumber: String, password: String): Result<AuthResponse> {
        return try {
            val request = LoginDto(phoneNumber, password)
            val response = RetrofitClient.apiService.login(request)

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                // ✅ Читаем errorBody ОДИН РАЗ и кэшируем
                val errorBody = try {
                    response.errorBody()?.string()
                } catch (e: Exception) {
                    null
                }

                // ✅ Парсим JSON ошибки, если есть
                val errorMessage = parseAuthError(errorBody)
                println("❌ ОШИБКА ВХОДА: ${response.code()} - $errorMessage")

                Result.failure(Exception(errorMessage))
            }
        } catch (e: IOException) {
            Result.failure(Exception("Нет соединения с сервером"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ✅ Вспомогательная функция для парсинга ошибки авторизации
    private fun parseAuthError(errorBody: String?): String {
        return try {
            if (errorBody.isNullOrEmpty()) return "Неверный номер телефона или пароль"

            // Пробуем распарсить JSON от сервера
            val json = org.json.JSONObject(errorBody)
            val title = json.optString("title", "")
            val detail = json.optString("detail", "")

            when {
                title.contains("Unauthorized", ignoreCase = true) -> "Неверный номер телефона или пароль"
                title.isNotEmpty() -> title
                detail.isNotEmpty() -> detail
                else -> "Неверный номер телефона или пароль"
            }
        } catch (e: Exception) {
            // Если не получилось распарсить — возвращаем дефолтное сообщение
            "Неверный номер телефона или пароль"
        }
    }

    // ==================== 👤 ПОЛЬЗОВАТЕЛИ ====================

    /**
     * 👤 ПОЛУЧЕНИЕ ДАННЫХ ПОЛЬЗОВАТЕЛЯ ПО ID
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает у сервера полную информацию о пользователе по его ID
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать профиль пользователя, отредактировать данные и т.д.
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пользователь не найден → "Ресурс не найден"
     * - Нет прав доступа → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету"
     */
    suspend fun getUserByID(userId: String): Result<UserDto> {
        return try {
            val response = RetrofitClient.apiService.getUserByID(userId)

            if (response.isSuccessful && response.body() != null) {
                // ✅ Успех: возвращаем данные пользователя
                Result.success(response.body()!!)
            } else {
                // ❌ Ошибка от сервера
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            // ❌ Ошибка сети или другая проблема
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 👥 ПОЛУЧЕНИЕ СПИСКА ВСЕХ ПОЛЬЗОВАТЕЛЕЙ (для админа)
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает у сервера список всех зарегистрированных пользователей
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог видеть и управлять пользователями
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Недостаточно прав → "Доступ запрещён. Недостаточно прав."
     * - Ошибка сервера → "Ошибка сервера. Попробуйте позже."
     */
    suspend fun getALLUsers(): Result<UserResponse> {
        return try {
            val response = RetrofitClient.apiService.getUserAll()

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    // ==================== 🛍️ ТОВАРЫ И УСЛУГИ ====================

    /**
     * 🛍️ ПОЛУЧЕНИЕ ВСЕХ ТОВАРОВ И УСЛУГ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает у сервера полный каталог товаров и услуг
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать пользователю список доступных товаров/услуг
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Каталог пуст → вернётся пустой список (не ошибка)
     * - Ошибка сервера → покажем "Ошибка сервера. Попробуйте позже."
     */
    suspend fun getAllProducts(): Result<ProductsResponse> {
        return try {
            val response = RetrofitClient.apiService.getAllProducts()

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * ✏️ ПОЛУЧЕНИЕ ТОВАРОВ В РЕЖИМЕ РЕДАКТИРОВАНИЯ (для админа/менеджера)
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает товары, которые можно редактировать (черновики, на модерации)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы админ/менеджер видел товары, которые ещё не опубликованы
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сети → "Нет подключения к интернету"
     */
    suspend fun getAllEdetingProducts(): Result<ProductsResponse> {
        return try {
            val response = RetrofitClient.apiService.getAllEdetingProducts()

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 🔍 ПОЛУЧЕНИЕ ОДНОГО ТОВАРА ПО ID
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает детальную информацию об одном товаре по его ID
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать страницу с подробным описанием товара
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Товар не найден → "Ресурс не найден"
     * - Ошибка сети → покажем понятное сообщение через ErrorHandler
     */
    suspend fun getProductById(productId: String): Result<ProductDto> {
        return try {
            val response = RetrofitClient.apiService.getProductById(productId)

            if (response.isSuccessful && response.body() != null) {
                val product = response.body()!!
                println("✅ Продукт получен: ${product.productName}")
                Result.success(product)
            } else {
                val error = ErrorHandler.handleApiError(response)
                println("❌ ОШИБКА: ${response.code()} - $error")
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            println("❌ ИСКЛЮЧЕНИЕ: ${e.message}")
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 🔍 ПОЛУЧЕНИЕ ТОВАРОВ КОНКРЕТНОГО УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает все товары/услуги, которые относятся к одному УПК
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать товары конкретного учебного производственного комплекса
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - УПК не найден → "Ресурс не найден"
     * - Ошибка сети → обработаем через ErrorHandler
     */
    suspend fun getProductsByYpk(ypkId: String): Result<ProductsResponse> {
        return try {
            val response = RetrofitClient.apiService.getProductsByYpk(ypkId)

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                println("❌ ОШИБКА: ${response.code()} - $error")
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            println("❌ ИСКЛЮЧЕНИЕ: ${e.message}")
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    // ==================== 📦 ЗАКАЗЫ ====================

    /**
     * 📦 СОЗДАНИЕ НОВОГО ЗАКАЗА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет на сервер данные нового заказа (товар, комментарий, пользователь)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог оформить заказ на товар или услугу
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Товар снят с продажи → "Товар недоступен"
     * - Ошибка валидации → покажем какие поля нужно исправить
     * - Ошибка сети → "Нет подключения к интернету"
     */
    suspend fun createNewOrder(createOrderDto: CreateOrderDto): Result<Unit> {
        return try {
            val response = RetrofitClient.apiService.addNewOrder(createOrderDto)

            if (response.isSuccessful) {
                // ✅ Заказ успешно создан
                Result.success(Unit)
            } else {
                // ❌ Ошибка при создании заказа
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 📋 ПОЛУЧЕНИЕ ВСЕХ ЗАКАЗОВ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает у сервера список всех заказов в системе
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор видел все заказы для управления
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Недостаточно прав → "Доступ запрещён"
     * - Ошибка сервера → "Ошибка сервера. Попробуйте позже."
     */
    suspend fun getAllOrders(): Result<OrdersResponse> {
        return try {
            val response = RetrofitClient.apiService.getAllOrders()

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 📋 ПОЛУЧЕНИЕ ЗАКАЗОВ С УЧЁТОМ РОЛИ ПОЛЬЗОВАТЕЛЯ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - В зависимости от роли (Admin/Manager/DefaultUser) запрашивает нужные заказы:
     *   • Admin → все заказы
     *   • Manager → только назначенные ему заказы
     *   • DefaultUser → только его личные заказы
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы каждый пользователь видел только те заказы, которые ему разрешено видеть
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Неизвестная роль → "Неизвестная роль: [роль]"
     * - Ошибка сети → обработаем через ErrorHandler
     */
    suspend fun getOrdersForRoles(role: String): Result<OrdersResponse> {
        return try {
            // 🔹 Выбираем нужный эндпоинт в зависимости от роли
            val response = when (role) {
                "Admin" -> RetrofitClient.apiService.getAllOrders()
                "Manager" -> RetrofitClient.apiService.getOrdersForManager()
                "DefaultUser" -> RetrofitClient.apiService.getOrdersForUser()
                else -> return Result.failure(Exception("Неизвестная роль: $role"))
            }

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 🔍 ПОЛУЧЕНИЕ ОДНОГО ЗАКАЗА ПО ID
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает детальную информацию об одном заказе по его ID
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать страницу с подробной информацией о заказе
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Заказ не найден → "Ресурс не найден"
     * - Нет прав → "Доступ запрещён"
     */
    suspend fun getOrderById(orderId: String): Result<OrderDto> {
        return try {
            val response = RetrofitClient.apiService.getOrderById(orderId)

            if (response.isSuccessful && response.body() != null) {
                val order = response.body()!!
                println("✅ Заказ получен: ${order.id}")
                Result.success(order)
            } else {
                val error = ErrorHandler.handleApiError(response)
                println("❌ ОШИБКА: ${response.code()} - $error")
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            println("❌ ИСКЛЮЧЕНИЕ: ${e.message}")
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    // ==================== 🏢 УПК (УЧЕБНО-ПРОИЗВОДСТВЕННЫЕ КОМПЛЕКСЫ) ====================

    /**
     * 🏢 ПОЛУЧЕНИЕ ВСЕХ УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает у сервера список всех учебно-производственных комплексов
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать пользователю список доступных УПК
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Список пуст → вернётся пустой список (не ошибка)
     * - Ошибка сервера → покажем через ErrorHandler
     */
    suspend fun getAllUpks(): Result<YpkResponse> {
        return try {
            val response = RetrofitClient.apiService.getAllYpk()

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 🔍 ПОЛУЧЕНИЕ ОДНОГО УПК ПО ID
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает детальную информацию об одном УПК по его ID
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать страницу с подробной информацией об УПК
     */
    suspend fun getUpkById(upkId: String): Result<YpksDto> {
        return try {
            val response = RetrofitClient.apiService.getYpkById(upkId)

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * ➕ СОЗДАНИЕ НОВОГО УПК
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет на сервер данные для создания нового УПК
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы администратор мог добавить новый учебно-производственный комплекс
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - УПК с таким именем уже есть → "Конфликт данных"
     * - Ошибка валидации → покажем какие поля нужно исправить
     */
    suspend fun addNewYpk(newYpk: CreateYpkDto): Result<String> {
        return try {
            val response = RetrofitClient.apiService.addNewYpk(newYpk)

            if (response.isSuccessful && response.body() != null) {
                val newYpkId = response.body()!!
                Result.success(newYpkId)
            } else {
                val error = ErrorHandler.handleApiError(response)
                println("❌ ОШИБКА: ${response.code()} - $error")
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            println("❌ ИСКЛЮЧЕНИЕ: ${e.message}")
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    // ==================== 💬 ОТЗЫВЫ ====================

    /**
     * 💬 ПОЛУЧЕНИЕ ВСЕХ ОТЗЫВОВ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает у сервера список всех отзывов
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать пользователям отзывы о товарах и услугах
     */
    suspend fun getAllFeedbacks(): Result<FeedbackResponse> {
        return try {
            val response = RetrofitClient.apiService.getAllFeedback()

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 🔍 ПОЛУЧЕНИЕ ОДНОГО ОТЗЫВА ПО ID
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает детальную информацию об одном отзыве
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы показать страницу с подробным отзывом
     */
    suspend fun getFeedbackById(feedbackId: String): Result<FeedbackDto> {
        return try {
            val response = RetrofitClient.apiService.getFeedbackById(feedbackId)

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * ✍️ ДОБАВЛЕНИЕ НОВОГО ОТЗЫВА
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Отправляет на сервер новый отзыв с текстом, оценкой и (опционально) фото
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы пользователь мог оставить отзыв о товаре или услуге
     *
     * ✅ ЧТО БУДЕТ ЕСЛИ ОШИБКА:
     * - Пустой комментарий → "Комментарий обязателен"
     * - Неверная оценка → "Оценка должна быть от 1 до 5"
     * - Ошибка загрузки фото → отзыв сохранится без фото
     */
    suspend fun addNewFeedback(
        comment: String,
        raiting: Int,
        imageUri: Uri? = null,
        context: Context
    ): Result<String> {
        return try {
            // 🔹 Создаём RequestBody для текстовых полей
            val commentBody = comment.toRequestBody("text/plain".toMediaType())
            val raitingBody = raiting.toString().toRequestBody("text/plain".toMediaType())

            // 🔹 Создаём Part для изображения (если пользователь выбрал фото)
            val imagePart = imageUri?.let { uri -> createImagePart(uri, context) }

            // 🔹 Отправляем запрос на сервер
            val response = RetrofitClient.apiService.addNewFeedback(
                comment = commentBody,
                raiting = raitingBody,
                image = imagePart
            )

            if (response.isSuccessful && response.body() != null) {
                val feedbackId = response.body()!!
                println("✅ Feedback создан с ID: $feedbackId")
                Result.success(feedbackId)
            } else {
                val error = ErrorHandler.handleApiError(response)
                println("❌ ОШИБКА: ${response.code()} - $error")
                Result.failure(Exception(error))
            }

        } catch (e: Exception) {
            println("❌ ИСКЛЮЧЕНИЕ: ${e.message}")
            e.printStackTrace()
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }

    /**
     * 🔧 Вспомогательный метод: конвертация Uri в MultipartBody.Part
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Берёт изображение из галереи (Uri)
     * - Создаёт временный файл в кэше приложения
     * - Копирует изображение во временный файл
     * - Возвращает объект, готовый для отправки на сервер
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Retrofit не умеет отправлять Uri напрямую, нужен файл
     * - Временный файл удаляется автоматически при очистке кэша
     *
     * @param uri Ссылка на изображение в галерее
     * @param context Контекст приложения (нужен для доступа к файлам)
     * @return Готовый Part для отправки в multipart-запросе
     */
    private fun createImagePart(uri: Uri, context: Context): MultipartBody.Part {
        // 🔹 Открываем поток чтения из Uri
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть изображение")

        // 🔹 Создаём временный файл в кэше приложения
        val tempFile = File.createTempFile("feedback_image", ".jpg", context.cacheDir)

        // 🔹 Копируем изображение во временный файл
        inputStream.use { input ->
            tempFile.outputStream().use { output ->
                input?.copyTo(output)
            }
        }

        // 🔹 Создаём RequestBody из файла
        val requestBody = tempFile.asRequestBody("image/jpeg".toMediaType())

        // 🔹 Возвращаем Part с именем "Image" (как ожидает сервер)
        return MultipartBody.Part.createFormData("Image", tempFile.name, requestBody)
    }

    // ==================== 📊 СПРАВОЧНИКИ ====================

    /**
     * 📊 ПОЛУЧЕНИЕ ВСЕХ СТАТУСОВ ТОВАРОВ
     *
     * ✅ ЧТО ДЕЛАЕТ:
     * - Запрашивает у сервера список статусов товаров (Черновик, Опубликовано и т.д.)
     *
     * ✅ ЗАЧЕМ НУЖНО:
     * - Чтобы при создании/редактировании товара можно было выбрать статус
     */
    suspend fun getAllStatusProducts(): Result<StatusProductResponse> {
        return try {
            println("📤 ЗАПРОС: GET /api/StatusProduct/All")

            val response = RetrofitClient.apiService.getAllStatusProduct()

            if (response.isSuccessful && response.body() != null) {
                val statusProducts = response.body()!!
                println("✅ Получено статусов: ${statusProducts.statusProducts.size}")
                Result.success(statusProducts)
            } else {
                val error = ErrorHandler.handleApiError(response)
                Result.failure(Exception(error))
            }
        } catch (e: Exception) {
            Result.failure(Exception(ErrorHandler.handleException(e)))
        }
    }
}