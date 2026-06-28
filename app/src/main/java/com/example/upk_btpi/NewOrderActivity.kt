package com.example.upk_btpi

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.upk_btpi.Models.Order.CreateOrderDto
import com.example.upk_btpi.Models.Product.ProductDto
import com.example.upk_btpi.Retrofit.AuthRepository
import com.example.upk_btpi.Utils.ErrorHandler
import com.example.upk_btpi.databinding.ActivityNewOrderBinding
import kotlinx.coroutines.launch

/**
 * 📦 ЭКРАН ОФОРМЛЕНИЯ НОВОГО ЗАКАЗА
 *
 * ✅ ЛОГИКА КОММЕНТАРИЕВ ПО РОЛЯМ:
 * - DefaultUser: только userComment (комментарий заказчика)
 * - Manager: только customersComment (комментарий исполнителя)
 * - Admin: оба комментария
 */
class NewOrderActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNewOrderBinding
    private val authRepository = AuthRepository()
    private var productId: String? = null
    private var userRole: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityNewOrderBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 🔹 Получаем данные из SharedPreferences
        val productPrefs = getSharedPreferences("product_prefs", 0)
        productId = productPrefs.getString("selected_product_id", null)

        val authPrefs = getSharedPreferences("auth_prefs", 0)
        val userId = authPrefs.getString("user_id", null)
        userRole = authPrefs.getString("user_role", "DefaultUser")

        // 🔹 Проверки
        if (productId.isNullOrEmpty()) {
            showErrorAndFinish("ID продукта не найден")
            return
        }
        if (userId.isNullOrEmpty()) {
            showErrorAndFinish("Пользователь не авторизован")
            return
        }

        // 🔹 Настраиваем интерфейс по роли
        setupUIByRole()

        // 🔹 Загружаем информацию о товаре
        loadInfo(productId!!)

        // 🔹 Обработчики кнопок
        binding.buttonBack.setOnClickListener { finish() }
        binding.buttonReliase.setOnClickListener {
            doNewOrder(userId!!, productId!!)
        }
    }

    /**
     * 🔐 Настройка UI по роли пользователя
     */
    private fun setupUIByRole() {
        when (userRole) {
            "DefaultUser" -> {
                // 👤 Только свой комментарий
                binding.textView1.visibility = android.view.View.GONE
                binding.editTextTextCustomerComment.visibility = android.view.View.GONE
                binding.textView2.text = "Ваш комментарий:"
                binding.editTextTextUserComment.hint = "Напишите ваш комментарий к заказу"
            }
            "Manager" -> {
                // 👔 Только комментарий исполнителя
                binding.textView2.visibility = android.view.View.GONE
                binding.editTextTextUserComment.visibility = android.view.View.GONE
                binding.textView1.visibility = android.view.View.VISIBLE
                binding.textView1.text = "Комментарий исполнителя:"
                binding.editTextTextCustomerComment.hint = "Напишите комментарий от исполнителя"
            }
            "Admin" -> {
                // 👑 Оба комментария
                binding.textView1.visibility = android.view.View.VISIBLE
                binding.textView1.text = "Комментарий исполнителя:"
                binding.editTextTextCustomerComment.visibility = android.view.View.VISIBLE
                binding.editTextTextCustomerComment.hint = "Комментарий от исполнителя"

                binding.textView2.visibility = android.view.View.VISIBLE
                binding.textView2.text = "Комментарий заказчика:"
                binding.editTextTextUserComment.visibility = android.view.View.VISIBLE
                binding.editTextTextUserComment.hint = "Комментарий от заказчика"
            }
            else -> setupUIByRoleForDefaultUser()
        }
    }

    private fun setupUIByRoleForDefaultUser() {
        binding.textView1.visibility = android.view.View.GONE
        binding.editTextTextCustomerComment.visibility = android.view.View.GONE
        binding.textView2.text = "Ваш комментарий:"
        binding.editTextTextUserComment.hint = "Напишите ваш комментарий к заказу"
    }

    private fun loadInfo(productId: String) {
        lifecycleScope.launch {
            try {
                val result = authRepository.getProductById(productId)

                result.onSuccess { product ->
                    displayProduct(product)
                }

                result.onFailure { error ->
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@NewOrderActivity,
                            title = "Ошибка",
                            message = ErrorHandler.handleException(error),
                            onPositive = { finish() }
                        )
                    }
                }
            } catch (e: Exception) {
                handleUnexpectedError(e)
                finish()
            }
        }
    }

    private fun displayProduct(product: ProductDto) {
        binding.textViewNameProduct.text = product.productName ?: "Без названия"
        binding.textViewCost.text = "${product.productCost} ₽"
        binding.textViewInfo.text = product.productInfo?.takeIf { it.isNotEmpty() } ?: "Нет описания"
    }

    /**
     * 📤 Оформление заказа с правильной логикой комментариев
     */
    private fun doNewOrder(userId: String, newProductId: String) {
        val userCommentRaw = binding.editTextTextUserComment.text?.toString()?.trim()
        val managerCommentRaw = binding.editTextTextCustomerComment.text?.toString()?.trim()

        // ✅ Определяем комментарии по роли
        val finalUserComment = when (userRole) {
            "DefaultUser", "Admin" -> userCommentRaw?.takeIf { it.isNotEmpty() }
            else -> null
        }

        val finalManagerComment = when (userRole) {
            "Manager", "Admin" -> managerCommentRaw?.takeIf { it.isNotEmpty() }
            else -> null
        }

        // 🔹 Валидация
        if (finalUserComment.isNullOrEmpty() && finalManagerComment.isNullOrEmpty()) {
            showErrorInField("Введите комментарий к заказу")
            return
        }

        binding.buttonReliase.isEnabled = false
        binding.buttonReliase.text = "Отправка..."

        lifecycleScope.launch {
            try {
                val createOrderDto = CreateOrderDto(
                    productId = newProductId,
                    statusOrderId = "a3a89ae5-9acb-4fb5-9b88-e6b9ffa5994f",
                    customersComment = finalManagerComment,  // ✅ Может быть null
                    userComment = finalUserComment           // ✅ Может быть null
                )

                val result = authRepository.createNewOrder(createOrderDto)

                result.onSuccess {
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@NewOrderActivity,
                            title = "Заказ оформлен",
                            message = "✅ Ваш заказ успешно принят в обработку",
                            onPositive = { finish() }
                        )
                    }
                }

                result.onFailure { error ->
                    if (!isFinishing && !isDestroyed) {
                        ErrorHandler.showDialog(
                            context = this@NewOrderActivity,
                            title = "Ошибка заказа",
                            message = ErrorHandler.handleException(error)
                        )
                    }
                    resetButton()
                }

            } catch (e: Exception) {
                handleUnexpectedError(e)
                resetButton()
            }
        }
    }

    private fun resetButton() {
        binding.buttonReliase.isEnabled = true
        binding.buttonReliase.text = "Оформить"
    }

    private fun showErrorInField(message: String) {
        if (binding.editTextTextUserComment.visibility == android.view.View.VISIBLE) {
            binding.editTextTextUserComment.error = message
            binding.editTextTextUserComment.requestFocus()
        } else if (binding.editTextTextCustomerComment.visibility == android.view.View.VISIBLE) {
            binding.editTextTextCustomerComment.error = message
            binding.editTextTextCustomerComment.requestFocus()
        }
    }

    private fun showErrorAndFinish(message: String) {
        if (!isFinishing && !isDestroyed) {
            ErrorHandler.showDialog(context = this, title = "Ошибка", message = message)
        }
        finish()
    }

    private fun handleUnexpectedError(e: Exception) {
        e.printStackTrace()
        if (!isFinishing && !isDestroyed) {
            ErrorHandler.showDialog(
                context = this@NewOrderActivity,
                title = "Ошибка",
                message = "Произошла непредвиденная ошибка. Попробуйте позже."
            )
        }
    }
}