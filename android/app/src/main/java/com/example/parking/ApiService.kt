// app/src/main/java/com/example/parking/ApiService.kt
package com.example.parking

import retrofit2.Response
import retrofit2.http.*

interface ApiService {

    /** 1. POST /register_user → создать пользователя (users + profiles) */
    @POST("register")
    suspend fun register(@Body request: RegisterRequest): Response<RegisterResponse>

    /** 2. GET /profile/{phone} → получить профиль (balance, created_at и т.д.) */
    @GET("profile/{phone}")
    suspend fun getProfile(@Path("phone") phone: String): Response<ProfileDto>

    /** 3. GET /cars/{phone} → получить список машин текущего пользователя */
    @GET("cars/{phone}")
    suspend fun getCars(@Path("phone") phone: String): Response<CarsDto>

    /** 4. POST /cars/add → добавить машину в таблицу cars */
    @POST("cars/add")
    suspend fun addCar(@Body request: CarAddRequest): Response<CarAddResponse>

    /** 5. GET /parkings/{id} → получить данные парковки */
    @GET("parkings/{id}")
    suspend fun getParking(@Path("id") id: String): ParkingDto

    /** POST /topup → пополнить баланс */
    @POST("topup")
    suspend fun topUp(@Body request: TopUpRequest): Response<StatusResponse>

    /** DELETE /user/{phone} */
    @DELETE("user/{phone}")
    suspend fun deleteUser(@Path("phone") phone: String): Response<StatusResponse>

    @GET("/history/{phone}")
    suspend fun getHistory(@Path("phone") phone: String): Response<List<ParkingHistoryItem>>

}
