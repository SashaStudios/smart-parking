package com.example.parking

import android.os.Bundle
import android.widget.ImageButton          // ← импортируем тип
import androidx.appcompat.app.AppCompatActivity

class FinishedTodayActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_finished)

        // ищем кнопку-стрелку и закрываем Activity
        findViewById<ImageButton>(R.id.btnBackFin).setOnClickListener { finish() }
    }
}
