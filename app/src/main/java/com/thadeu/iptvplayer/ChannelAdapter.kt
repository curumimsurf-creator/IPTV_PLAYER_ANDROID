package com.thadeu.iptvplayer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ChannelAdapter(
    private val isFav: (String) -> Boolean,
    private val onPlay: (Channel) -> Unit,
    private val onStar: (Channel, Int) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    private var items: List<Channel> = emptyList()
    var playingUrl: String? = null

    fun submit(list: List<Channel>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val name: TextView = v.findViewById(R.id.itemName)
        val group: TextView = v.findViewById(R.id.itemGroup)
        val star: ImageButton = v.findViewById(R.id.itemStar)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val ch = items[position]
        h.name.text = ch.name
        h.group.text = ch.groups.joinToString(", ")
        h.name.setTextColor(if (ch.url == playingUrl) 0xFFE53935.toInt() else 0xFFFFFFFF.toInt())
        h.star.setImageResource(
            if (isFav(ch.url)) android.R.drawable.btn_star_big_on else android.R.drawable.btn_star_big_off
        )
        h.itemView.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onPlay(items[p])
        }
        h.star.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p != RecyclerView.NO_POSITION) onStar(items[p], p)
        }
    }
}
