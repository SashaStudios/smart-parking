// app/src/main/java/com/example/parking/TopUpActivity.kt
package com.example.parking

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class TopUpActivity : AppCompatActivity() {

    private lateinit var etSum: EditText
    private lateinit var tvInfo: TextView
    private lateinit var btnPay: Button
    private lateinit var btnBack: ImageButton
    private lateinit var paymentMethodContainer: LinearLayout

    // Наш текущий баланс (получается из FastAPI /profile/{phone})
    private var currentBalance = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_topup)

        // 1) Привязываем View
        etSum = findViewById(R.id.etSum)
        tvInfo = findViewById(R.id.tvInfo)
        btnPay = findViewById(R.id.btnPay)
        btnBack = findViewById(R.id.btnBackTop)
        paymentMethodContainer = findViewById(R.id.paymentMethodContainer)

        // 2) Сразу при старте получаем текущий баланс и ставим на экран
        loadCurrentBalance()

        // 3) Кнопка «Назад» просто закрывает экран
        btnBack.setOnClickListener {
            finish()
        }

        // 4) Слушатель текста в поле суммы
        etSum.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val entered = s?.toString()?.toIntOrNull() ?: 0
                if (entered >= 10) {
                    tvInfo.text = "Баланс после пополнения: ${currentBalance + entered}₽"
                    btnPay.text = "Оплатить ${entered}₽"
                    btnPay.isEnabled = true
                } else {
                    tvInfo.text = "Минимальная сумма: 10₽"
                    btnPay.text = "Оплатить 0₽"
                    btnPay.isEnabled = false
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // 5) Лёгкий Toast при нажатии на «Способ оплаты»
        paymentMethodContainer.setOnClickListener {
            Toast.makeText(this, "Выбран способ: Система быстрых платежей", Toast.LENGTH_SHORT).show()
        }

        // 6) При нажатии «Оплатить X₽» делаем POST /topup
        btnPay.setOnClickListener {
            val sum = etSum.text.toString().toIntOrNull() ?: 0
            if (sum >= 10) {
                val phone = getSharedPreferences("user", MODE_PRIVATE)
                    .getString("phone", null)
                if (phone.isNullOrBlank()) {
                    Toast.makeText(this, "Сначала зарегистрируйтесь", Toast.LENGTH_SHORT).show()
                    finish()
                    return@setOnClickListener
                }
                performTopUp(phone, sum)
            }
        }
    }

    /**
     * GET /profile/{phone} → забираем balance_rub и сохраняем в currentBalance.
     * После этого обновляем подсказку «Баланс после пополнения» (если сумма уже введена).
     */
    private fun loadCurrentBalance() {
        val phone = getSharedPreferences("user", MODE_PRIVATE)
            .getString("phone", null) ?: return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Используем Retrofit ApiClient.service.getProfile(phone)
                val resp = ApiClient.service.getProfile(phone)
                if (resp.isSuccessful) {
                    val profile = resp.body()!!
                    currentBalance = profile.balance_rub
                    withContext(Dispatchers.Main) {
                        // Если пользователь не успел ввести ничего, просто оставляем «Минимальная сумма…»
                        val entered = etSum.text.toString().toIntOrNull() ?: 0
                        if (entered >= 10) {
                            tvInfo.text = "Баланс после пополнения: ${currentBalance + entered}₽"
                            btnPay.text = "Оплатить ${entered}₽"
                            btnPay.isEnabled = true
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                // В случае ошибки – оставляем currentBalance = 0
            }
        }
    }

    /**
     * POST /topup – отправляем { "phone": "...", "amount": sum }
     * При успешном ответе (200 OK) закрываем Activity с RESULT_OK.
     */
    private fun performTopUp(phone: String, sum: Int) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val json = JSONObject().apply {
                    put("phone", phone)
                    put("amount", sum)
                }
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = json.toString().toRequestBody(mediaType)

                val request = Request.Builder()
                    .url("http://10.0.2.2:8000/topup")
                    .post(body)
                    .build()

                val client = OkHttpClient()
                val response = client.newCall(request).execute()

                if (response.isSuccessful) {
                    response.close()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@TopUpActivity,
                            "Баланс успешно пополнен",
                            Toast.LENGTH_SHORT
                        ).show()
                        setResult(RESULT_OK)
                        finish()
                    }
                } else {
                    val err = response.body?.string() ?: "Неизвестная ошибка"
                    response.close()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@TopUpActivity,
                            "Ошибка сервера: $err",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@TopUpActivity,
                        "Не удалось соединиться с сервером",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}
