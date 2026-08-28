package com.mw.churchattendance.ui.checkin

import android.annotation.SuppressLint
import androidx.core.content.ContextCompat
import com.mw.churchattendance.R
import com.mw.churchattendance.data.model.CheckInSlot
import com.mw.churchattendance.databinding.ItemCheckInChildBinding
import com.mw.churchattendance.util.UtilsMethods.getAgeFromDob
import com.mw.churchattendance.util.recyclerview.DataBoundAdapter
import com.mw.churchattendance.util.recyclerview.DataBoundViewHolder

/**
 * One row per child. The wristband chip is a slot, not a property of the child — it fills in
 * when a tag off the shelf is scanned and empties again at check-out.
 */
class CheckInChildAdapter(
    private val onPresentToggled: (String) -> Unit,
    private val onWristbandSlotTapped: (String) -> Unit
) : DataBoundAdapter<ItemCheckInChildBinding>(R.layout.item_check_in_child) {

    private var items: List<CheckInSlot> = emptyList()
    private var awaitingChildId: String? = null

    override fun bindItem(
        holder: DataBoundViewHolder<ItemCheckInChildBinding>?,
        position: Int,
        payloads: MutableList<Any>?
    ) {
        val binding = holder?.binding ?: return
        val slot = items[position]
        val context = binding.root.context

        binding.tvChildName.text = slot.child.name
        binding.tvChildClass.text = "${slot.child.childClass} · ${slot.child.getAgeFromDob()}"

        binding.cbPresent.setOnCheckedChangeListener(null)
        binding.cbPresent.isChecked = slot.present || slot.alreadyCheckedIn
        binding.cbPresent.isEnabled = !slot.alreadyCheckedIn
        binding.cbPresent.setOnCheckedChangeListener { _, _ ->
            onPresentToggled(slot.child.childId)
        }

        val awaitingThis = awaitingChildId == slot.child.childId
        binding.tvWristband.text = when {
            slot.alreadyCheckedIn && slot.wristbandId != null ->
                context.getString(R.string.already_checked_in) + " · " + shortId(slot.wristbandId)
            slot.alreadyCheckedIn -> context.getString(R.string.already_checked_in)
            awaitingThis -> context.getString(R.string.waiting_for_scan)
            slot.wristbandId != null -> "Wristband " + shortId(slot.wristbandId)
            else -> context.getString(R.string.tap_to_scan_wristband)
        }
        binding.tvWristband.setTextColor(
            ContextCompat.getColor(
                context,
                when {
                    awaitingThis -> R.color.color_primary
                    slot.wristbandId != null -> R.color.status_green
                    else -> R.color.label_text
                }
            )
        )

        val selectable = !slot.alreadyCheckedIn && (slot.present || slot.wristbandId != null)
        binding.cardWristband.isEnabled = selectable
        binding.cardWristband.alpha = if (selectable) 1f else 0.5f
        binding.cardWristband.setOnClickListener {
            if (selectable) onWristbandSlotTapped(slot.child.childId)
        }
    }

    private fun shortId(tagId: String) = "·" + tagId.takeLast(6)

    override fun getItemCount(): Int = items.size

    @SuppressLint("NotifyDataSetChanged")
    fun submit(slots: List<CheckInSlot>, awaitingChildId: String?) {
        items = slots
        this.awaitingChildId = awaitingChildId
        notifyDataSetChanged()
    }
}
