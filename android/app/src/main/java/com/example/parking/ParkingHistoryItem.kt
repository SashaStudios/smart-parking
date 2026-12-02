// app/src/main/java/com/example/parking/ParkingHistoryItem.kt
package com.example.parking

/**
 * Kotlin data-class, который соответствует JSON-объекту из FastAPI.
 * Поля должны совпадать по именам и типам с Pydantic-моделью ParkingHistoryItemOut.
 */
data class ParkingHistoryItem(
    val plateNumber: String,
    val parkingId:   String,
    val startTs:     Long,
    val endTs:       Long,
    val chargeRub:   Int
)
