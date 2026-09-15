package com.mw.churchattendance.data.model

import android.os.Parcelable
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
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

    /**
     * Who else may collect these children, as free text names.
     *
     * Free text rather than a linked record on purpose: the grandmother who collects on the
     * third Sunday of the month is never going to have an account, and a list the desk can
     * actually maintain in ten seconds is worth more than a referential one nobody fills in.
     * Empty means "the registered parent only", which is the safe reading.
     */
    val authorisedCollectors: List<String> = emptyList(),

    /** Free text the desk must see before releasing a child — custody arrangements, mostly. */
    val collectionNotes: String = "",

    /** Written by DemoDataSeeder so the same seeder can take it back out again. */
    val demo: Boolean = false,

    val createdAt: Long = 0L
) : Parcelable
