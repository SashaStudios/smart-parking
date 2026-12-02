// app/src/main/java/com/example/parking/CarInputActivity.kt
package com.example.parking

import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.MenuItem
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class CarInputActivity : AppCompatActivity() {

    private lateinit var etPlate: EditText
    private lateinit var btnConfirm: ImageView
    private lateinit var toolbar: MaterialToolbar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_car_input)

        // 1) Настраиваем Toolbar
        toolbar = findViewById(R.id.toolbarCarInput)
        toolbar.setNavigationOnClickListener {
            finish()
        }

        // 2) Привязываем View
        etPlate = findViewById(R.id.etPlate)
        btnConfirm = findViewById(R.id.btnConfirm)

        // 3) Настраиваем фильтр, чтобы принимать только:
        //    – Кириллические заглавные буквы А–Я и Ё
        //    – Цифры 0–9
        etPlate.filters = arrayOf(InputFilter { source, start, end, dest, dstart, dend ->
            val allowedRegex = Regex("[А-ЯЁ0-9]")
            val filtered = StringBuilder()
            for (i in start until end) {
                val ch = source[i]
                if (allowedRegex.matches(ch.toString())) {
                    filtered.append(ch)
                }
            }
            filtered.toString()
        })

        // 4) По умолчанию кнопка «галочка» неактивна (полупрозрачна)
        btnConfirm.isEnabled = false
        btnConfirm.alpha = 0.3f

        // 5) Когда пользователь вводит текст, активируем кнопку, если не пусто
        etPlate.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val enabled = !s.isNullOrBlank()
                btnConfirm.isEnabled = enabled
                btnConfirm.alpha = if (enabled) 1.0f else 0.3f
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // 6) По клику на «галочку» отправляем POST /cars/add
        btnConfirm.setOnClickListener {
            val inputText = etPlate.text.toString().trim()
            if (inputText.isEmpty()) {
                Toast.makeText(this, "Введите номер автомобиля", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            // Приводим к заглавным (хотя InputFilter уже допускает только заглавные кириллические и цифры)
            val plate = inputText.uppercase()

            // Получаем телефон зарегистрированного пользователя
            val phone = getSharedPreferences("user", MODE_PRIVATE)
                .getString("phone", null)
            if (phone.isNullOrBlank()) {
                Toast.makeText(this, "Сначала зарегистрируйтесь", Toast.LENGTH_SHORT).show()
                finish()
                return@setOnClickListener
            }

            // Отправляем запрос в FastAPI
            addCarToServer(phone, plate)
        }
    }

    /**
     * Отправляем POST-запрос в FastAPI: "/cars/add" с JSON { phone, plate_number }.
     * При успехе – возвращаем RESULT_OK и закрываем активность.
     */
    private fun addCarToServer(phone: String, plate: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = OkHttpClient()
                val jsonObject = JSONObject().apply {
                    put("phone", phone)
                    put("plate_number", plate)
                }
                val jsonString = jsonObject.toString()
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = jsonString.toRequestBody(mediaType)

                val request = Request.Builder()
                    .url("http://10.0.2.2:8000/cars/add")
                    .post(body)
                    .build()

                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    // 200 OK → возвращаем RESULT_OK и закрываем
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@CarInputActivity,
                            "Машина добавлена",
                            Toast.LENGTH_SHORT
                        ).show()
                        setResult(RESULT_OK)
                        finish()
                    }
                } else {
                    val err = response.body?.string() ?: "Неизвестная ошибка"
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@CarInputActivity,
                            "Ошибка сервера: $err",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@CarInputActivity,
                        "Не удалось соединиться с сервером",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}
