package com.mw.churchattendance.data.model

import android.os.Parcelable
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import kotlinx.parcelize.Parcelize

/**
 * A room children are grouped into for the session — crèche, Saints A, Teen, and so on.
 *
 * The document id IS the room's name, the same trick the tags collection uses for NFC ids.
 * `Child.childClass` and `Attendance.className` have always held the name as free text, and a
 * separate generated id would mean every screen joining on a string anyway while allowing two
 * rooms to claim the same name. Making the name the key removes the duplicate outright.
 *
 * The cost is that renaming a room is not an edit — it is a new document plus a fan-out across
 * the children in it. Rooms are named once a year at most, so that is the right way round.
 */
@IgnoreExtraProperties
@Parcelize
data class Classroom(
    @DocumentId val name: String = "",

    /** Youngest room first, so the picker reads the way the building is laid out. */
    val sortOrder: Int = 0
) : Parcelable
