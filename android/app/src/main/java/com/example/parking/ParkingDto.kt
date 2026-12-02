
package com.example.parking

data class ParkingDto(
    val id: String,
    val address: String,
    val capacity: Int,
    val price: Int,
    val plates: List<String>
)
