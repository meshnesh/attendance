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

    /**
     * Who physically took the child, as the desk recorded it at the time.
     *
     * [checkedOutByUid] is the staff member operating the phone — useful for "who released
     * this", useless for "who walked out with the child", which is the question a safeguarding
     * review actually asks. Null on records written before the field existed, and on a bulk
     * end-of-session release, which is exactly the case [closedInBulk] marks.
     */
    val collectedByName: String? = null,

    /**
     * True when this record was closed by "end session — return all" rather than by somebody
     * collecting the child. It means nobody was seen to take them; it must never be mistaken
     * for a real collection when the register is read back.
     */
    val closedInBulk: Boolean = false,

    val checkedInByUid: String = "",
    val checkedOutByUid: String? = null
)
