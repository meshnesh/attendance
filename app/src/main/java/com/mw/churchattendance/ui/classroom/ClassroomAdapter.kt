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
    val selected: Boolean,
    /** The trailing "Add a room" entry, which picks nothing and opens the name prompt. */
    val isAddRow: Boolean = false
)

class ClassroomAdapter(
    private val onPicked: (String?) -> Unit,
    private val onAddRoom: () -> Unit = {},
    /** Long-press offers rename and remove. Null row name means "All rooms", which has neither. */
    private val onManage: (String) -> Unit = {}
) : DataBoundAdapter<ItemClassroomBinding>(R.layout.item_classroom) {

    private var items: List<ClassroomRow> = emptyList()

    override fun bindItem(
        holder: DataBoundViewHolder<ItemClassroomBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val row = items[position]
        val context = binding.root.context

        binding.tvRoomName.text = when {
            row.isAddRow -> context.getString(R.string.add_room)
            row.name == null -> context.getString(R.string.all_rooms)
            else -> row.label
        }
        binding.tvRoomCount.text = if (row.childrenInside == 0) {
            ""
        } else {
            context.resources.getQuantityString(
                R.plurals.room_children_inside, row.childrenInside, row.childrenInside
            )
        }

        if (row.isAddRow) {
            binding.tvRoomName.setTextColor(context.getColor(R.color.color_primary))
            binding.ivSelected.visibility = View.INVISIBLE
            binding.root.setOnClickListener { onAddRoom() }
            binding.root.setOnLongClickListener(null)
            binding.root.isLongClickable = false
            return
        }

        binding.tvRoomName.setTextColor(context.getColor(R.color.black))
        binding.ivSelected.visibility = if (row.selected) View.VISIBLE else View.INVISIBLE
        binding.root.setOnClickListener { onPicked(row.name) }

        // "All rooms" is the absence of a filter, not a room, so there is nothing to rename.
        val name = row.name
        if (name == null) {
            binding.root.setOnLongClickListener(null)
            binding.root.isLongClickable = false
        } else {
            binding.root.setOnLongClickListener {
                onManage(name)
                true
            }
        }
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(rows: List<ClassroomRow>) {
        items = rows
        notifyDataSetChanged()
    }
}
