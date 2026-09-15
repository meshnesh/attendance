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
    private val clickListener: RecyclerViewClickListener,
    /** Long-press opens the family for editing. Tapping still starts a check-in. */
    private val onLongPress: (Child) -> Unit = {}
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
        // An allergy outranks "here today": the desk needs to see it while the family is still
        // standing in front of them, not after they have walked the child to a room.
        when {
            item.hasSafeguardingNote -> {
                binding.tvStatus.text = context.getString(R.string.allergy_flag)
                binding.tvStatus.setTextColor(
                    ContextCompat.getColor(context, R.color.high_priority_text)
                )
            }

            item.checkedIn -> {
                binding.tvStatus.text = context.getString(R.string.present_today)
                binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.status_green))
            }

            else -> binding.tvStatus.text = ""
        }

        binding.root.setOnClickListener { clickListener.onClick(item) }
        binding.root.setOnLongClickListener {
            onLongPress(item)
            true
        }
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(families: List<Child>) {
        items = families
        notifyDataSetChanged()
    }
}
