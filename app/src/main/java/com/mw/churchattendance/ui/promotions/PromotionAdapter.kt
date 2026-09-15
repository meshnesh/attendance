package com.mw.churchattendance.ui.promotions

import android.annotation.SuppressLint
import com.mw.churchattendance.R
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.databinding.ItemPromotionBinding
import com.mw.churchattendance.util.recyclerview.DataBoundAdapter
import com.mw.churchattendance.util.recyclerview.DataBoundViewHolder

class PromotionAdapter : DataBoundAdapter<ItemPromotionBinding>(R.layout.item_promotion) {

    private var items: List<Child> = emptyList()

    override fun bindItem(
        holder: DataBoundViewHolder<ItemPromotionBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val child = items[position]

        binding.tvName.text = child.name
        binding.tvAge.text = child.ageLabel
        binding.tvMove.text = binding.root.context.getString(
            R.string.promotion_row,
            child.childClass.ifBlank { "—" },
            child.room
        )
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(children: List<Child>) {
        items = children
        notifyDataSetChanged()
    }
}
