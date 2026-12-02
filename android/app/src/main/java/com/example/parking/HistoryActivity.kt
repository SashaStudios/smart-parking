// app/src/main/java/com/example/parking/HistoryActivity.kt
package com.example.parking

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*

class HistoryActivity : AppCompatActivity() {

    private lateinit var rvHistory: RecyclerView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        // 1) Настраиваем Toolbar (MaterialToolbar уже сам рисует стрелку назад)
        val toolbar: com.google.android.material.appbar.MaterialToolbar =
            findViewById(R.id.toolbar_history)
        setSupportActionBar(toolbar)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        // Все остальные атрибуты (заголовок, цвет) настроили в XML

        // 2) RecyclerView
        rvHistory = findViewById(R.id.rvHistory)
        rvHistory.layoutManager = LinearLayoutManager(this)

        // 3) Берём phone из SharedPreferences, как раньше
        val prefs = getSharedPreferences("user", MODE_PRIVATE)
        val phone = prefs.getString("phone", null)
        if (phone.isNullOrEmpty()) {
            Toast.makeText(this, "Сначала войдите в аккаунт", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // 4) Загрузка истории из FastAPI в фоне
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val response = ApiClient.service.getHistory(phone)
                if (response.isSuccessful && response.body() != null) {
                    val historyList = response.body()!!
                    withContext(Dispatchers.Main) {
                        if (historyList.isEmpty()) {
                            Toast.makeText(
                                this@HistoryActivity,
                                "История парковок пуста",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        rvHistory.adapter = HistoryAdapter(historyList)
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@HistoryActivity,
                            "Не удалось загрузить историю: ${response.code()}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@HistoryActivity,
                        "Ошибка при загрузке истории",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // Обрабатываем нажатие “← Назад” на тулбаре
    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
