package com.example.parking

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class MenuAdapter(
    private val titles: List<String>,
    private val click: (Int) -> Unit
) : RecyclerView.Adapter<MenuAdapter.Holder>() {

    inner class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val tv: TextView = v.findViewById(R.id.itemText)
        init { v.setOnClickListener { click(bindingAdapterPosition) } }
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): Holder =
        Holder( LayoutInflater.from(p.context)
            .inflate(R.layout.item_menu, p, false) )

    override fun getItemCount() = titles.size
    override fun onBindViewHolder(h: Holder, i: Int) { h.tv.text = titles[i] }
}
