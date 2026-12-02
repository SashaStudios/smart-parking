package com.example.parking

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.parking.databinding.ActivityProfileBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

class ProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileBinding
    private val client = OkHttpClient()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Инициализируем ViewBinding
        binding = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Настраиваем тулбар (AppBar) как ActionBar
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            title = "Личные данные"
            setDisplayHomeAsUpEnabled(true)
            // стрелка «назад» будет белой
            binding.toolbar.setTitleTextColor(Color.WHITE)
            binding.toolbar.navigationIcon?.setTint(Color.WHITE)
        }

        // Получаем сохранённый телефон
        val prefs = getSharedPreferences("user", MODE_PRIVATE)
        val phone = prefs.getString("phone", null) ?: run {
            finish()
            return
        }
        binding.tvPhoneValue.text = phone

        // Обработка нажатия «Выйти»
        binding.tvLogout.setOnClickListener {
            prefs.edit().remove("phone").apply()
            Toast.makeText(this, "Вы вышли из аккаунта", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, PhoneInputActivity::class.java))
            finish()
        }

        // Обработка нажатия «Удалить учётную запись»
        binding.tvDeleteAccount.setOnClickListener {
            CoroutineScope(Dispatchers.IO).launch {
                val request = Request.Builder()
                    .url("http://10.0.2.2:8000/user/$phone")
                    .delete()
                    .build()
                try {
                    val resp = client.newCall(request).execute()
                    if (resp.isSuccessful) {
                        runOnUiThread {
                            Toast.makeText(
                                this@ProfileActivity,
                                "Аккаунт удалён",
                                Toast.LENGTH_SHORT
                            ).show()
                            prefs.edit().clear().apply()
                            startActivity(Intent(this@ProfileActivity, PhoneInputActivity::class.java))
                            finish()
                        }
                    } else {
                        runOnUiThread {
                            Toast.makeText(
                                this@ProfileActivity,
                                "Не удалось удалить аккаунт на сервере",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    resp.close()
                } catch (e: Exception) {
                    e.printStackTrace()
                    runOnUiThread {
                        Toast.makeText(
                            this@ProfileActivity,
                            "Ошибка соединения",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    // Обработка нажатия стрелки «назад» в тулбаре
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return if (item.itemId == android.R.id.home) {
            finish()
            true
        } else {
            super.onOptionsItemSelected(item)
        }
    }
}
