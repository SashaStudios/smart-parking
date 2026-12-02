// app/src/main/java/com/example/parking/PhoneInputActivity.kt
package com.example.parking

import android.content.Intent
import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.parking.databinding.ActivityPhoneInputBinding

class PhoneInputActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhoneInputBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1) Сразу проверяем, не сохранён ли уже телефон в SharedPreferences
        val prefs = getSharedPreferences("user", MODE_PRIVATE)
        if (prefs.contains("phone")) {
            // Если ключ "phone" уже есть, считаем, что пользователь залогинен, уходим сразу в MainActivity
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        // 2) Инициализируем ViewBinding и ставим layout
        binding = ActivityPhoneInputBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 3) Предзаполняем "+7"
        binding.etPhone.setText("+7")

        // 4) Нажатие на кнопку "Далее"
        binding.btnNext.setOnClickListener {
            val number = binding.etPhone.text.toString().trim()

            // Проверяем корректность: минимум 11 символов и глобальный формат
            if (!PhoneNumberUtils.isGlobalPhoneNumber(number) || number.length < 11) {
                Toast.makeText(this, "Введите корректный номер", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Переходим в CodeInputActivity, но НЕ сохраняем телефон в prefs пока код не подтверждён
            val intent = Intent(this, CodeInputActivity::class.java)
            intent.putExtra("phone", number)
            startActivity(intent)
            finish()
        }
    }
}
