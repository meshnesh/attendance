package com.mw.churchattendance.data.model

import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

/**
 * One child's presence for one session, and a safeguarding record — create and update only.
 *
 * [sessionDate] is "yyyy-MM-dd" so "today" is an equality match rather than a timestamp range.
 * The tag ids are snapshots of what was used that day: reissuing a wristband next week must not
 * rewrite last week's record.
 */
@IgnoreExtraProperties
data class Attendance(
    @DocumentId val id: String = "",

    val childId: String = "",
    val childName: String = "",
    val className: String = "",

    val parentId: String = "",
    val parentName: String = "",

    val sessionDate: String = "",
    val checkInTime: Long = 0L,
    val checkOutTime: Long? = null,

    val wristbandId: String? = null,
    val fobId: String? = null,

    val checkedInByUid: String = "",
    val checkedOutByUid: String? = null
)
