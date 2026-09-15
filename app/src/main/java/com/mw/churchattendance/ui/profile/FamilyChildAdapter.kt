package com.mw.churchattendance.ui.profile

import android.annotation.SuppressLint
import android.view.View
import com.mw.churchattendance.R
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.databinding.ItemFamilyChildBinding
import com.mw.churchattendance.util.recyclerview.DataBoundAdapter
import com.mw.churchattendance.util.recyclerview.DataBoundViewHolder

/** The children already on file for a family, each editable or removable in place. */
class FamilyChildAdapter(
    private val onEdit: (Child) -> Unit,
    private val onRemove: (Child) -> Unit
) : DataBoundAdapter<ItemFamilyChildBinding>(R.layout.item_family_child) {

    private var items: List<Child> = emptyList()

    override fun bindItem(
        holder: DataBoundViewHolder<ItemFamilyChildBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val child = items[position]
        val context = binding.root.context

        binding.tvChildName.text = child.name

        // Says where the child is *now*, and — when the two disagree — that the stored room has
        // not caught up yet. A helper looking at this screen should not have to know that
        // promotions are applied separately to understand why the register says something else.
        binding.tvChildMeta.text = if (child.needsPromotion) {
            context.getString(
                R.string.child_meta_pending_move, child.room, child.ageLabel, child.childClass
            )
        } else {
            context.getString(R.string.child_meta, child.room, child.ageLabel)
        }

        val flag = listOf(child.allergies, child.notes)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        binding.tvChildFlag.text = flag
        binding.tvChildFlag.visibility = if (flag.isBlank()) View.GONE else View.VISIBLE

        binding.btnEditChild.setOnClickListener { onEdit(child) }
        binding.btnRemoveChild.setOnClickListener { onRemove(child) }
        binding.root.setOnClickListener { onEdit(child) }
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(children: List<Child>) {
        items = children
        notifyDataSetChanged()
    }
}
