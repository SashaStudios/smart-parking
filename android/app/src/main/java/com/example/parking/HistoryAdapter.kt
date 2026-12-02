// app/src/main/java/com/example/parking/HistoryAdapter.kt
package com.example.parking

import android.text.SpannableString
import android.text.Spanned
import android.text.style.SuperscriptSpan
import android.text.style.SubscriptSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.*

class HistoryAdapter(
    private val items: List<ParkingHistoryItem>
) : RecyclerView.Adapter<HistoryAdapter.HistoryViewHolder>() {

    // ViewHolder держит ссылки на TextView’ы внутри item_history.xml
    class HistoryViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTimeRange: TextView     = view.findViewById(R.id.tvItemTimeRange)
        val tvPlate: TextView         = view.findViewById(R.id.tvItemPlate)
        val tvParkingId: TextView     = view.findViewById(R.id.tvItemParkingId)
        val tvCharge: TextView        = view.findViewById(R.id.tvItemCharge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_history, parent, false)
        return HistoryViewHolder(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        val item = items[position]

        // 1) Формируем строку времени без каких-либо span’ов: просто "HH:mm → HH:mm"
        val startText = formatTs(item.startTs)
        val endText   = if (item.endTs > 0L) formatTs(item.endTs) else "--:--"
        holder.tvTimeRange.text = "$startText → $endText"

        // 2) Номер машины
        holder.tvPlate.text = item.plateNumber

        // 3) Парковка: id
        holder.tvParkingId.text = "Парковка: ${item.parkingId}"

        // 4) Сумма
        holder.tvCharge.text = "Сумма: ${item.chargeRub} ₽"
    }

    // Пример функции форматирования timestamp (в миллисекундах) в "HH:mm"
    private fun formatTs(ts: Long): String {
        val date = Date(ts * 1000) // если ts в секундах; иначе уберите умножение
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(date)
    }
}