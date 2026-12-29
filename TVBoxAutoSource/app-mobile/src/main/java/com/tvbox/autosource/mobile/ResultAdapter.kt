package com.tvbox.autosource.mobile

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.tvbox.autosource.core.ValidatedSource
import com.tvbox.autosource.mobile.databinding.ItemSourceBinding

class ResultAdapter : RecyclerView.Adapter<ResultAdapter.VH>() {

    private val items = mutableListOf<ValidatedSource>()

    fun submit(list: List<ValidatedSource>) {
        items.clear(); items.addAll(list); notifyDataSetChanged()
    }

    class VH(val b: ItemSourceBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemSourceBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val s = items[position]
        with(holder.b) {
            tvName.text = s.name.ifBlank { (if (s.type.name == "LIVE") "直播源" else "多仓接口") }
            tvUrl.text = s.url
            tvMeta.text = buildString {
                append("分 ${s.score}  ")
                if (s.latencyMs >= 0) append("延迟 ${s.latencyMs}ms  ")
                if (s.type.name == "LIVE") append("频道 ${s.channelCount}")
                else append("仓 ${s.siteCount}")
            }
            tvType.text = if (s.type.name == "LIVE") "直播" else "多仓"
        }
    }

    override fun getItemCount(): Int = items.size
}
