// app/src/main/java/com/example/parking/StatusResponse.kt
package com.example.parking

/**
 * Универсальный ответ { "status": "ok" } для addCar, parkings/update и topup
 */
data class StatusResponse(
    val status: String
)
