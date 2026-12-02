// app/src/main/java/com/example/parking/dtos/CarAddResponse.kt
package com.example.parking

/**
 * Ответ от POST /cars/add:
 * { "status": "ok" } или { "status": "already_exists" }
 */
data class CarAddResponse(
    val status: String
)
