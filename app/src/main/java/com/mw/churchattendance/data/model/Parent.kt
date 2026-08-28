package com.mw.churchattendance.data.model

import android.os.Parcelable
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Exclude
import kotlinx.parcelize.Parcelize

/**
 * A parent/guardian. Firestore generates the id; no fob appears here, because a fob is stock
 * the family borrows for one session.
 *
 * Every field needs a default — Firestore requires a no-arg constructor to deserialize.
 */
@IgnoreExtraProperties
@Parcelize
data class Parent(
    @DocumentId val parentId: String = "",
    val name: String = "",
    val phone: String = "",
    val createdAt: Long = 0L
) : Parcelable
