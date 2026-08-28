package com.mw.churchattendance.data.model

import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

/**
 * Audit trail of one loan. Closed by setting [returnedAt] rather than deleted, so the record of
 * who held which tag on which day survives. The rules refuse client deletes for that reason.
 */
@IgnoreExtraProperties
data class TagAssignment(
    @DocumentId val id: String = "",
    val tagId: String = "",
    val tagType: String = "",
    val parentId: String = "",
    val childId: String? = null,
    val assignedAt: Long = 0L,
    val returnedAt: Long? = null,
    val assignedByUid: String = "",
    val returnedByUid: String? = null
)
