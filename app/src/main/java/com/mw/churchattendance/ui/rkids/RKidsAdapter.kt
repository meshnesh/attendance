package com.mw.churchattendance.ui.rkids

import android.annotation.SuppressLint
import androidx.core.content.ContextCompat
import com.mw.churchattendance.R
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.databinding.ItemKidsBinding
import com.mw.churchattendance.util.recyclerview.DataBoundAdapter
import com.mw.churchattendance.util.recyclerview.DataBoundViewHolder
import com.mw.churchattendance.util.recyclerview.RecyclerViewClickListener

class RKidsAdapter(
    private val clickListener: RecyclerViewClickListener
) : DataBoundAdapter<ItemKidsBinding>(R.layout.item_kids) {

    private var items: List<Child> = emptyList()

    override fun bindItem(
        holder: DataBoundViewHolder<ItemKidsBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val item = items[position]
        binding.item = item
        binding.executePendingBindings()

        val context = binding.root.context
        if (item.checkedIn) {
            binding.tvStatus.text = context.getString(R.string.present_today)
            binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.status_green))
        } else {
            binding.tvStatus.text = ""
        }

        binding.root.setOnClickListener { clickListener.onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(families: List<Child>) {
        items = families
        notifyDataSetChanged()
    }
}
