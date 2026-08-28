package com.mw.churchattendance.ui.taglist

import android.annotation.SuppressLint
import androidx.core.content.ContextCompat
import com.mw.churchattendance.R
import com.mw.churchattendance.data.model.TagType
import com.mw.churchattendance.data.model.TagPoolItem
import com.mw.churchattendance.databinding.ItemTagBinding
import com.mw.churchattendance.util.recyclerview.DataBoundAdapter
import com.mw.churchattendance.util.recyclerview.DataBoundViewHolder

class TagListAdapter(
    private val onReturn: (TagPoolItem) -> Unit
) : DataBoundAdapter<ItemTagBinding>(R.layout.item_tag) {

    private var items: List<TagPoolItem> = emptyList()

    override fun bindItem(
        holder: DataBoundViewHolder<ItemTagBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val item = items[position]
        val context = binding.root.context

        val typeLabel = if (item.tagType == TagType.FOB) "Fob" else "Wristband"
        binding.tvTagId.text = "$typeLabel ·${item.tagId.takeLast(6)}"
        binding.icTagType.setImageResource(
            if (item.tagType == TagType.FOB) R.drawable.ic_key_fob else R.drawable.ic_child_bracelet
        )

        if (item.isAvailable) {
            binding.tvHolder.setText(R.string.available)
            binding.tvHolder.setTextColor(ContextCompat.getColor(context, R.color.status_green))
            binding.btnReturn.visibility = android.view.View.GONE
        } else {
            binding.tvHolder.text = "Out with ${item.heldBy}"
            binding.tvHolder.setTextColor(ContextCompat.getColor(context, R.color.status_orange))
            binding.btnReturn.visibility = android.view.View.VISIBLE
            binding.btnReturn.setOnClickListener { onReturn(item) }
        }
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(pool: List<TagPoolItem>) {
        items = pool
        notifyDataSetChanged()
    }
}
