package com.mw.churchattendance.ui.classroom

import android.annotation.SuppressLint
import android.view.View
import com.mw.churchattendance.R
import com.mw.churchattendance.databinding.ItemClassroomBinding
import com.mw.churchattendance.util.recyclerview.DataBoundAdapter
import com.mw.churchattendance.util.recyclerview.DataBoundViewHolder

/**
 * One row of the room picker.
 *
 * [name] is null for the "All rooms" row, matching the null that means "do not filter"
 * everywhere else, so the desk's setting is not a special case invented for the UI.
 */
data class ClassroomRow(
    val name: String?,
    val label: String,
    val childrenInside: Int,
    val selected: Boolean
)

class ClassroomAdapter(
    private val onPicked: (String?) -> Unit
) : DataBoundAdapter<ItemClassroomBinding>(R.layout.item_classroom) {

    private var items: List<ClassroomRow> = emptyList()

    override fun bindItem(
        holder: DataBoundViewHolder<ItemClassroomBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val row = items[position]

        binding.tvRoomName.text = row.label
        binding.tvRoomCount.text = if (row.childrenInside == 0) {
            ""
        } else {
            binding.root.context.resources.getQuantityString(
                R.plurals.room_children_inside, row.childrenInside, row.childrenInside
            )
        }
        binding.ivSelected.visibility = if (row.selected) View.VISIBLE else View.INVISIBLE
        binding.root.setOnClickListener { onPicked(row.name) }
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(rows: List<ClassroomRow>) {
        items = rows
        notifyDataSetChanged()
    }
}
