// app/src/main/java/com/example/parking/CodeInputActivity.kt
package com.example.parking

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.parking.databinding.ActivityCodeInputBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class CodeInputActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCodeInputBinding
    private val client = OkHttpClient()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1) Если по какой-то причине ключ "phone" всё ещё есть в prefs (старый сеанс?), значит пользователь уже залогинен
        val prefs = getSharedPreferences("user", MODE_PRIVATE)
        if (prefs.contains("phone")) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        // 2) Инициализируем ViewBinding и ставим layout
        binding = ActivityCodeInputBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 3) Достаём телефон из Intent (его передали из PhoneInputActivity)
        val phone = intent.getStringExtra("phone") ?: run {
            // Если вдруг phone отсутствует — выходим
            finish()
            return
        }
        binding.tvPhone.text = phone

        // 4) Ограничиваем длину кода 4 символами
        binding.etCode.filters = arrayOf(InputFilter.LengthFilter(4))
        binding.etCode.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (s?.length == 4) {
                    val code = s.toString()
                    // 4.1) Проверка жёстко «1111»
                    if (code != "1111") {
                        Toast.makeText(
                            this@CodeInputActivity,
                            "Неверный код",
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }

                    // 4.2) Код верный — сохраняем номер телефона в SharedPreferences
                    prefs.edit().putString("phone", phone).apply()

                    // 4.3) Асинхронно шлём POST /register на сервер, чтобы зарегистрировать или получить internal_id
                    CoroutineScope(Dispatchers.IO).launch {
                        val json = JSONObject().apply {
                            put("phone", phone)
                            put("code", code)
                        }
                        val mediaType = "application/json; charset=utf-8".toMediaType()
                        val body = json.toString().toRequestBody(mediaType)
                        val request = Request.Builder()
                            .url("http://10.0.2.2:8000/register")
                            .post(body)
                            .build()
                        try {
                            val resp = client.newCall(request).execute()
                            if (!resp.isSuccessful) {
                                resp.close()
                                runOnUiThread {
                                    Toast.makeText(
                                        this@CodeInputActivity,
                                        "Ошибка сервера при регистрации",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            } else {
                                resp.close()
                                // Если успешно зарегистрировались/получили internal_id, переходим в MainActivity
                                runOnUiThread {
                                    startActivity(
                                        Intent(
                                            this@CodeInputActivity,
                                            MainActivity::class.java
                                        )
                                    )
                                    finish()
                                }
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                            runOnUiThread {
                                Toast.makeText(
                                    this@CodeInputActivity,
                                    "Не удалось подключиться к серверу",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                // Не используется
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                // Не используется
            }
        })
    }
}
