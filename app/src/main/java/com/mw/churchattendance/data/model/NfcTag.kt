package com.mw.churchattendance.data.model

import android.os.Parcelable
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Exclude
import kotlinx.parcelize.Parcelize

enum class TagType {
    WRISTBAND, // worn by a child
    FOB        // held by the parent as the claim ticket
}

/**
 * A piece of church hardware. The document id IS the NFC tag id, so a scan is a direct document
 * lookup — no query, no index.
 *
 * The current holder lives here rather than being derived from assignment history, which makes
 * claiming a tag a single-document write that cannot half-apply.
 */
@IgnoreExtraProperties
@Parcelize
data class NfcTag(
    @DocumentId val tagId: String = "",
    val tagType: String = TagType.WRISTBAND.name,
    val label: String? = null,

    val heldByParentId: String? = null,
    val heldByChildId: String? = null,
    val assignedAt: Long? = null,

    val firstSeen: Long = 0L,
    val lastUsed: Long = 0L
) : Parcelable {

    @get:Exclude
    val isAvailable: Boolean get() = heldByParentId == null

    @get:Exclude
    val type: TagType
        get() = runCatching { TagType.valueOf(tagType) }.getOrDefault(TagType.WRISTBAND)
}
