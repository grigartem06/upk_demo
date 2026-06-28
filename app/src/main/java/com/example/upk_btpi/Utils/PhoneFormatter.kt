// Utils/PhoneFormatter.kt
package com.example.upk_btpi.Utils

object PhoneFormatter {

    /**
     * Нормализует номер телефона к формату +7XXXXXXXXXX
     * Принимает: +7 xxx xxx xx xx, 8 xxx xxx xx xx, 7xxxxxxxxxx, 8xxxxxxxxxx
     * Возвращает: +7XXXXXXXXXX (11 символов)
     */
    fun normalize(phone: String): String {
        // Удаляем все нецифровые символы
        val digitsOnly = phone.replace("\\D".toRegex(), "")

        return when {
            // Если начинается с 8 (российский код)
            digitsOnly.startsWith("8") && digitsOnly.length == 11 -> {
                "+7" + digitsOnly.substring(1)
            }
            // Если начинается с 7
            digitsOnly.startsWith("7") && digitsOnly.length == 11 -> {
                "+" + digitsOnly
            }
            // Если начинается с +7
            digitsOnly.startsWith("+7") && digitsOnly.length == 12 -> {
                digitsOnly
            }
            // Если 10 цифр (без кода страны)
            digitsOnly.length == 10 -> {
                "+7" + digitsOnly
            }
            // В остальных случаях возвращаем как есть с +
            else -> {
                if (!digitsOnly.startsWith("+")) "+$digitsOnly" else digitsOnly
            }
        }
    }

    /**
     * Форматирует номер для отображения: +7 (XXX) XXX-XX-XX
     */
    fun formatForDisplay(phone: String): String {
        val normalized = normalize(phone).replace("\\D".toRegex(), "")

        return if (normalized.length >= 11) {
            "+7 (${normalized.substring(1, 4)}) ${normalized.substring(4, 7)}-${normalized.substring(7, 9)}-${normalized.substring(9, 11)}"
        } else {
            phone
        }
    }

    /**
     * Проверка валидности российского номера
     */
    fun isValidRussianPhone(phone: String): Boolean {
        val digitsOnly = phone.replace("\\D".toRegex(), "")
        return (digitsOnly.startsWith("8") && digitsOnly.length == 11) ||
                (digitsOnly.startsWith("7") && digitsOnly.length == 11) ||
                (digitsOnly.startsWith("+7") && digitsOnly.length == 12) ||
                (digitsOnly.length == 10)
    }
}