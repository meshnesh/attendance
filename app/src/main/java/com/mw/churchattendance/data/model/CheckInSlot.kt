package com.mw.churchattendance.data.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * One row of the check-in screen: a child, whether they are here today, and which wristband off
 * the shelf they have been handed. [wristbandId] is null until a tag is scanned.
 */
@Parcelize
data class CheckInSlot(
    val child: Child,
    val present: Boolean = false,
    val wristbandId: String? = null,
    val alreadyCheckedIn: Boolean = false
) : Parcelable
