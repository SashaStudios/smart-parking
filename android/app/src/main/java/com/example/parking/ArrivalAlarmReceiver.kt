// app/src/main/java/com/example/parking/ArrivalAlarmReceiver.kt
package com.example.parking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import android.app.NotificationManager
import java.util.*

class ArrivalAlarmReceiver : BroadcastReceiver() {

    companion object {
        // Тот же ID канала, что и в MainActivity
        const val NOTIF_CHANNEL_ID = "parking_notifications"
    }

    override fun onReceive(context: Context, intent: Intent) {
        // Получаем данные из Intent
        val parkingId = intent.getStringExtra("parking_id") ?: "–"
        val price = intent.getIntExtra("price", 0)

        // Строим уведомление
        val notification = NotificationCompat.Builder(context, NOTIF_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Парковка $parkingId")
            .setContentText("Вы припарковались 5 мин назад. Цена: $price ₽/ч")
            .setAutoCancel(true)
            .build()

        // Отправляем уведомление с положительным ID
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifId = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        nm.notify(notifId, notification)
    }
}
