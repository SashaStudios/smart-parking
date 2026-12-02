// app/src/main/java/com/example/parking/TopUpRequest.kt
package com.example.parking

/**
 * Тело запроса для POST /topup:
 * {
 *   "phone": "+7...",
 *   "amount": 100
 * }
 */
data class TopUpRequest(
    val phone: String,
    val amount: Int
)
