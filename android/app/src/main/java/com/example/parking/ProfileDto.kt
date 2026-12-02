// app/src/main/java/com/example/parking/dtos/ProfileDto.kt
package com.example.parking

import com.google.gson.annotations.SerializedName

/**
 * Ответ от GET /profile/{phone}:
 * {
 *   "phone": "+7...",
 *   "internal_id": 1,
 *   "balance_rub": 0,
 *   "created_at": "2025-06-20T12:34:56"
 * }
 */
data class ProfileDto(
    val phone: String,
    @SerializedName("internal_id")
    val internal_id: Int,
    @SerializedName("balance_rub")
    val balance_rub: Int,
    @SerializedName("created_at")
    val created_at: String
)
