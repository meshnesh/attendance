package com.mw.churchattendance.data.model

import android.os.Parcelable
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Exclude
import kotlinx.parcelize.Parcelize

/**
 * A registered child.
 *
 * [parentName] and [parentPhone] are copied from the parent deliberately: Firestore has no
 * joins, and family lookup shows all three together, so denormalising makes that screen one
 * query instead of one read per row. Renaming a parent fans out to their children — see
 * TagRepository.renameParent.
 *
 * [IgnoreExtraProperties] is not decoration. Every document in this collection carries a stray
 * `stability` boolean that nothing in this codebase ever wrote, and without the annotation
 * Firestore logs a warning for it once per document per read — a hundred-odd lines every time a
 * snapshot lands. It also makes a rolling upgrade safe: an older handset has to be able to read a
 * document a newer one wrote without tripping over a field it has never heard of.
 */
@IgnoreExtraProperties
@Parcelize
data class Child(
    @DocumentId val childId: String = "",
    val name: String = "",
    val dob: Long = 0L,
    val childClass: String = "",

    val parentId: String = "",
    val parentName: String = "",
    val parentPhone: String = "",

    // Named without an "is" prefix on purpose: Firestore's mapper strips "is" from getters,
    // so a property called isCheckedIn would be stored as "checkedIn" and any code writing the
    // literal "isCheckedIn" would silently target a second, unrelated field.
    val checkedIn: Boolean = false,
    val lastCheckIn: Long? = null,
    val activeWristbandId: String? = null,

    val createdAt: Long = 0L
) : Parcelable
