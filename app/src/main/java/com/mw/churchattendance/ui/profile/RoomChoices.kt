package com.mw.churchattendance.ui.profile

import android.content.Context
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import com.mw.churchattendance.R
import com.mw.churchattendance.util.AgeBanding

/**
 * The room dropdown, shared by registration and by the child editor.
 *
 * There are exactly two answers and the widget has to keep them apart: "follow this child's age"
 * and "put this child in a named room and leave them there". The old screen offered a free text
 * field auto-filled from the date of birth, which collapsed the two — nothing downstream could
 * tell a room somebody meant from one that had simply been auto-filled years ago and gone stale.
 *
 * The first entry is therefore not a room at all. Picking it clears the override; picking
 * anything else sets one.
 */
object RoomChoices {

    /** Wired onto an [AutoCompleteTextView]; call [selectedOverride] to read the answer back. */
    fun bind(
        view: AutoCompleteTextView,
        context: Context,
        rooms: List<String>,
        dob: Long?,
        currentOverride: String?
    ) {
        val labels = labels(context, rooms, dob)
        view.setAdapter(
            ArrayAdapter(context, android.R.layout.simple_list_item_1, labels)
        )
        // setText on an AutoCompleteTextView filters the list against what was typed, which on a
        // non-editable dropdown leaves it showing one entry. The second argument turns that off.
        view.setText(
            currentOverride?.takeIf { it.isNotBlank() } ?: followAgeLabel(context, dob),
            false
        )
        view.tag = rooms
    }

    /**
     * What the user picked, as a [com.mw.churchattendance.data.model.Child.classOverride]:
     * null for "follow age", otherwise the room name.
     */
    fun selectedOverride(view: AutoCompleteTextView, context: Context): String? {
        val text = view.text?.toString().orEmpty()
        @Suppress("UNCHECKED_CAST")
        val rooms = view.tag as? List<String> ?: emptyList()
        return rooms.firstOrNull { it == text }
            ?: text.takeIf { it.isNotBlank() && !it.startsWith(context.getString(R.string.follow_age_prefix)) }
    }

    private fun labels(context: Context, rooms: List<String>, dob: Long?): List<String> =
        listOf(followAgeLabel(context, dob)) + rooms

    private fun followAgeLabel(context: Context, dob: Long?): String =
        context.getString(
            R.string.follow_age_label,
            dob?.let { AgeBanding.classForDob(it) } ?: AgeBanding.CRECHE
        )
}
