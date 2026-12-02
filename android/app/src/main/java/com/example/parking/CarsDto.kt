
package com.example.parking

/**
 * Ответ от GET /cars/{phone}:
 * {
 *   "phone": "+7...",
 *   "cars": ["DEMO", "DEMO"]
 * }
 */
data class CarsDto(
    val phone: String,
    val cars: List<String>
)
