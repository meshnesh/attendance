package com.mw.churchattendance.data.model

import android.os.Parcelable
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.mw.churchattendance.util.AgeBanding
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

    /**
     * The room as last *written*. Read [room] instead — this field is a cache.
     *
     * It used to be the truth, and that was the bug: it was stamped once at registration from
     * the date of birth and never looked at again, so a child who had a birthday stayed banded
     * where they were. Every screen filters on the room, so that child simply stopped appearing
     * on the handset for the room they had actually moved into — invisible to the helper
     * standing in front of them, with no way to fix it short of editing Firestore by hand.
     *
     * Nothing queries this server-side (all room filtering is in memory over the whole
     * collection), so it is safe for it to lag. `TagRepository.applyPromotions` brings it level
     * with [room] when the desk chooses to, which keeps console reads and CSV exports sane.
     */
    val childClass: String = "",

    /**
     * Set when this child is deliberately placed somewhere other than their age band — kept
     * back with a sibling, moved up early, a crèche child who is really a toddler. Null means
     * "follow the date of birth", which is what almost every child does.
     */
    val classOverride: String? = null,

    /**
     * How [childClass] came to hold what it holds: "auto" from the date of birth, "manual"
     * because somebody typed it. Blank marks a document written before the two were told apart,
     * and is what `reconcileClassrooms` looks for — a legacy child whose stored room disagrees
     * with their age band was placed there on purpose by somebody, and that intent has to be
     * captured as a real [classOverride] before the derived room starts ignoring it.
     */
    val classSource: String = "",

    val parentId: String = "",
    val parentName: String = "",
    val parentPhone: String = "",

    /**
     * What the room helper has to know before they take the child. Shown on every screen that
     * lists the child, not hidden behind a detail tap — an allergy nobody scrolled to is the
     * same as an allergy nobody recorded.
     */
    val allergies: String = "",
    val notes: String = "",

    // Named without an "is" prefix on purpose: Firestore's mapper strips "is" from getters,
    // so a property called isCheckedIn would be stored as "checkedIn" and any code writing the
    // literal "isCheckedIn" would silently target a second, unrelated field.
    val checkedIn: Boolean = false,
    val lastCheckIn: Long? = null,
    val activeWristbandId: String? = null,

    /** Written by DemoDataSeeder so the same seeder can take it back out again. */
    val demo: Boolean = false,

    val createdAt: Long = 0L
) : Parcelable {

    /**
     * The room this child is actually in today.
     *
     * Derived on every read rather than stored, so a birthday moves a child without anybody
     * having to remember to re-band them. A deliberate placement still wins — that is what
     * [classOverride] is for.
     */
    @get:Exclude
    val room: String
        get() = classOverride?.takeIf { it.isNotBlank() } ?: AgeBanding.classForDob(dob)

    /** True when [childClass] has fallen behind [room] and a promotion would move them. */
    @get:Exclude
    val needsPromotion: Boolean
        get() = childClass != room

    @get:Exclude
    val hasSafeguardingNote: Boolean
        get() = allergies.isNotBlank() || notes.isNotBlank()

    @get:Exclude
    val ageLabel: String
        get() = AgeBanding.ageLabel(dob)
}
