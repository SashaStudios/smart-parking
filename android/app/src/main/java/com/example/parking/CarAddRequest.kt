// app/src/main/java/com/example/parking/dtos/CarAddRequest.kt
package com.example.parking

import com.google.gson.annotations.SerializedName

/**
 * Запрос POST /cars/add с FormData или JSON:
 * { "phone": "+7...", "car_number": "DEMO" }
 */
data class CarAddRequest(
    val phone: String,
    @SerializedName("car_number")
    val car_number: String
)
