package com.mw.churchattendance.ui.checkin

import android.annotation.SuppressLint
import com.mw.churchattendance.R
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.databinding.ItemCheckoutChildBinding
import com.mw.churchattendance.util.recyclerview.DataBoundAdapter
import com.mw.churchattendance.util.recyclerview.DataBoundViewHolder

/** A checked-in child and the wristband they are currently wearing. */
data class CheckOutRow(
    val child: Child,
    val wristbandId: String?,
    val selected: Boolean = true
)

class CheckOutChildAdapter(
    private val onToggled: (String) -> Unit
) : DataBoundAdapter<ItemCheckoutChildBinding>(R.layout.item_checkout_child) {

    private var items: List<CheckOutRow> = emptyList()

    override fun bindItem(
        holder: DataBoundViewHolder<ItemCheckoutChildBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val row = items[position]

        binding.tvChildName.text = row.child.name
        binding.tvWristband.text = row.wristbandId
            ?.let { "${row.child.childClass} · wristband ·${it.takeLast(6)}" }
            ?: row.child.childClass

        binding.cbLeaving.setOnCheckedChangeListener(null)
        binding.cbLeaving.isChecked = row.selected
        binding.cbLeaving.setOnCheckedChangeListener { _, _ -> onToggled(row.child.childId) }
        binding.root.setOnClickListener { binding.cbLeaving.isChecked = !binding.cbLeaving.isChecked }
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(rows: List<CheckOutRow>) {
        items = rows
        notifyDataSetChanged()
    }
}
