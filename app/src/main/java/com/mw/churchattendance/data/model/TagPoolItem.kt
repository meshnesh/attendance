package com.mw.churchattendance.data.model

/** A row on the tag pool screen: the hardware plus who is holding it, if anyone. */
data class TagPoolItem(
    val tag: NfcTag,
    val heldBy: String? = null,
    val assignedAt: Long? = null
) {
    val isAvailable: Boolean get() = heldBy == null
    val tagId: String get() = tag.tagId
    val tagType: TagType get() = tag.type
}
