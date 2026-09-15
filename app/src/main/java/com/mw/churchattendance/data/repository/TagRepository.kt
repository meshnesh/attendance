package com.mw.churchattendance.data.repository

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.WriteBatch
import com.mw.churchattendance.data.auth.AuthRepository
import com.mw.churchattendance.data.model.Attendance
import com.mw.churchattendance.data.model.CheckInResult
import com.mw.churchattendance.data.model.CheckInSlot
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Family
import com.mw.churchattendance.data.model.NfcTag
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.model.TagAssignment
import com.mw.churchattendance.data.model.TagPoolItem
import com.mw.churchattendance.data.model.SyncStatus
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.model.TagType
import com.mw.churchattendance.data.remote.FirestoreSchema.Assignment
import com.mw.churchattendance.data.remote.FirestoreSchema.Attendance as AttendanceFields
import com.mw.churchattendance.data.remote.FirestoreSchema.Child as ChildFields
import com.mw.churchattendance.data.remote.FirestoreSchema.Collections
import com.mw.churchattendance.data.remote.FirestoreSchema.Parent as ParentFields
import com.mw.churchattendance.data.remote.FirestoreSchema.Tag as TagFields
import com.mw.churchattendance.data.remote.FirestoreSnapshot
import com.mw.churchattendance.data.remote.asFlow
import com.mw.churchattendance.data.remote.asSnapshotFlow
import com.mw.churchattendance.data.remote.emptyOnError
import com.mw.churchattendance.util.AgeBanding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single entry point for the check-in desk, backed by Firestore.
 *
 * The rule this class exists to enforce: a wristband or fob is church property on loan, bound to
 * a family only for the length of a session and immediately reusable once returned.
 *
 * Everything that changes more than one document goes through a WriteBatch. Batches are atomic
 * and — unlike transactions — they queue offline, which matters because a classroom with no
 * signal still has to be able to check a child in. See [commitLocally] for what "queue offline"
 * actually costs a caller.
 */
@Singleton
class TagRepository @Inject constructor(
    private val firestore: FirebaseFirestore?,
    private val authRepository: AuthRepository
) {

    private val db: FirebaseFirestore
        get() = firestore ?: error("Firestore unavailable — google-services.json is missing")

    private val parents get() = db.collection(Collections.PARENTS)
    private val children get() = db.collection(Collections.CHILDREN)
    private val tags get() = db.collection(Collections.TAGS)
    private val assignments get() = db.collection(Collections.TAG_ASSIGNMENTS)
    private val attendance get() = db.collection(Collections.ATTENDANCE)

    private val uid: String get() = authRepository.currentUid.orEmpty()

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    // ------------------------------------------------------------------- sync

    private val writeErrors = MutableStateFlow<String?>(null)

    /**
     * Commits the batch without waiting for the backend, and returns immediately.
     *
     * The write is applied to the local cache synchronously and persisted to Firestore's own
     * on-disk mutation queue, which survives process death and replays when the network comes
     * back. The Task that `commit()` returns, though, completes only on *server* acknowledgement
     * — so awaiting it leaves a classroom with no signal staring at a spinner for a check-in
     * that has in fact already succeeded. Return on the local write and let the SDK own delivery.
     *
     * Callers that genuinely need server truth — tests, mostly — should follow up with
     * [awaitPendingWrites] rather than reinstating the await here.
     *
     * Losing the network is not a failure as far as Firestore is concerned, so the listener
     * below fires only for real rejections: the rules refusing a write, or a malformed document.
     */
    private fun WriteBatch.commitLocally() {
        commit().addOnFailureListener { e ->
            Log.e(TAG, "Firestore rejected a batch: ${e.message}", e)
            writeErrors.value = e.message ?: "A change was rejected by the server"
        }
    }

    /** Suspends until every queued write has been acknowledged by the backend. */
    suspend fun awaitPendingWrites() {
        firestore?.waitForPendingWrites()?.await()
    }

    /** Dismisses a rejection the desk has seen and acted on. */
    fun clearSyncError() {
        writeErrors.value = null
    }

    /**
     * Live view of what has and has not reached the backend.
     *
     * The counts come from snapshot metadata rather than a tally of our own, so they stay honest
     * across process death: Firestore replays its queue on relaunch and the listener reports
     * whatever is still outstanding, including writes made by a previous run of the app.
     *
     * A function rather than a val because the attendance query is pinned to today's date, and
     * this repository is a singleton that outlives midnight on a device left switched on.
     */
    fun syncStatus(): Flow<SyncStatus> {
        if (firestore == null) return flowOf(SyncStatus())
        return combine(
            attendance
                .whereEqualTo(AttendanceFields.SESSION_DATE, today())
                .asSnapshotFlow<Attendance>()
                .emptyOnError(TAG, FirestoreSnapshot(emptyList(), 0, false)),
            tags.asSnapshotFlow<NfcTag>()
                .emptyOnError(TAG, FirestoreSnapshot(emptyList(), 0, false)),
            writeErrors
        ) { todaysAttendance, tagPool, error ->
            SyncStatus(
                pendingCheckIns = todaysAttendance.pendingWrites,
                pendingTags = tagPool.pendingWrites,
                offline = todaysAttendance.fromCache || tagPool.fromCache,
                lastError = error
            )
        }
    }

    // ------------------------------------------------------------------ people

    /**
     * Every registered child, kept live.
     *
     * The whole collection is loaded rather than queried per search. At a few hundred children
     * that is one cheap read the listener keeps warm, and it buys full substring search that
     * also works offline — neither of which Firestore queries can do. See SCHEMA.md.
     */
    val allChildren: Flow<List<Child>> =
        if (firestore == null) flowOf(emptyList())
        else children.orderBy(ChildFields.NAME, Query.Direction.ASCENDING)
            .asFlow<Child>()
            .emptyOnError(TAG, emptyList()) { writeErrors.value = it }

    val checkedInChildren: Flow<List<Child>> =
        allChildren.map { list -> list.filter { it.checkedIn } }

    fun searchChildren(query: String): Flow<List<Child>> {
        val needle = query.trim().lowercase()
        return allChildren.map { list ->
            if (needle.isEmpty()) list
            else list.filter {
                it.name.lowercase().contains(needle) ||
                    it.parentName.lowercase().contains(needle) ||
                    it.parentPhone.lowercase().contains(needle)
            }
        }
    }

    suspend fun getParent(parentId: String): Parent? =
        parents.document(parentId).get().await().toObject(Parent::class.java)

    suspend fun getChild(childId: String): Child? =
        children.document(childId).get().await().toObject(Child::class.java)

    suspend fun getChildrenOfParent(parentId: String): List<Child> =
        children.whereEqualTo(ChildFields.PARENT_ID, parentId).get().await()
            .toObjects(Child::class.java)

    suspend fun getFamily(parentId: String): Family? {
        val parent = getParent(parentId) ?: return null
        return Family(parent, getChildrenOfParent(parentId).sortedBy { it.dob })
    }

    suspend fun familyCount(): Int = parents.limit(1).get().await().size()

    /**
     * Registers a family. A parent already on file (same phone) gains the new children rather
     * than being duplicated, so a second visit to the desk does not split one family in two.
     */
    suspend fun registerFamily(parent: Parent, newChildren: List<Child>): String {
        val now = System.currentTimeMillis()

        val existing = parents.whereEqualTo("phone", parent.phone).limit(1).get().await()
            .toObjects(Parent::class.java).firstOrNull()

        val parentRef = existing?.let { parents.document(it.parentId) } ?: parents.document()
        val parentId = parentRef.id

        val batch = db.batch()
        batch.set(parentRef, parent.copy(parentId = parentId, createdAt = existing?.createdAt ?: now))

        newChildren.forEach { child ->
            batch.set(children.document(), child.stamped(parentId, parent, now))
        }
        batch.commitLocally()
        return parentId
    }

    /**
     * Adds children to a family that already exists.
     *
     * Separate from [registerFamily] on purpose. That method writes the parent document with a
     * `set`, which replaces it wholesale — reusing it to append a child to an existing family
     * silently erased `authorisedCollectors` and `collectionNotes`, because the caller had no
     * reason to be carrying them. Adding a child should not touch the parent at all.
     */
    suspend fun addChildren(parentId: String, newChildren: List<Child>) {
        if (newChildren.isEmpty()) return
        val parent = getParent(parentId) ?: return
        val now = System.currentTimeMillis()

        val batch = db.batch()
        newChildren.forEach { child ->
            batch.set(children.document(), child.stamped(parentId, parent, now))
        }
        batch.commitLocally()
    }

    /**
     * Fills in everything a child document owes to its parent and to the banding rules.
     *
     * [Child.classSource] is recorded here rather than inferred later, because "this child is in
     * Saints B" and "this child is in Saints B *on purpose*" are different facts and only the
     * screen that took the input can tell them apart. Getting it wrong in the safe direction —
     * marking a deliberate placement as automatic — is what silently moves a child on their
     * birthday, which is the bug this whole field exists to close.
     */
    private fun Child.stamped(parentId: String, parent: Parent, now: Long): Child {
        val deliberate = classOverride?.takeIf { it.isNotBlank() }
        return copy(
            parentId = parentId,
            parentName = parent.name,
            parentPhone = parent.phone,
            classOverride = deliberate,
            childClass = deliberate ?: AgeBanding.classForDob(dob),
            classSource = if (deliberate != null) ChildFields.SOURCE_MANUAL
            else ChildFields.SOURCE_AUTO,
            createdAt = if (createdAt == 0L) now else createdAt
        )
    }

    // ------------------------------------------------------------ editing people

    /**
     * Edits the parent, fanning the denormalised copies out across their children.
     *
     * Was `renameParent`, and was dead code: the repository could do it, nothing called it, and
     * a misspelled name at the desk was therefore permanent. The collector list and notes ride
     * along because they are edited on the same screen and a second batch would let one land
     * without the other.
     */
    suspend fun updateParent(
        parentId: String,
        name: String,
        phone: String,
        authorisedCollectors: List<String> = emptyList(),
        collectionNotes: String = ""
    ) {
        val batch = db.batch()
        batch.update(
            parents.document(parentId),
            mapOf(
                ParentFields.NAME to name,
                ParentFields.PHONE to phone,
                ParentFields.AUTHORISED_COLLECTORS to authorisedCollectors,
                ParentFields.COLLECTION_NOTES to collectionNotes
            )
        )
        getChildrenOfParent(parentId).forEach {
            batch.update(
                children.document(it.childId),
                mapOf(
                    ChildFields.PARENT_NAME to name,
                    ChildFields.PARENT_PHONE to phone
                )
            )
        }
        batch.commitLocally()
    }

    /**
     * Edits one child in place.
     *
     * The room is not taken as free text. Either the child follows their age band — override
     * null — or somebody has deliberately placed them, and that is stored as an override that
     * survives every future birthday. Writing `childClass` alone, which is what registration
     * used to do, is what let the stored room and the child's actual age drift apart.
     */
    suspend fun updateChild(
        childId: String,
        name: String,
        dob: Long,
        classOverride: String?,
        allergies: String = "",
        notes: String = ""
    ) {
        val deliberate = classOverride?.takeIf { it.isNotBlank() }
        children.document(childId).update(
            mapOf(
                ChildFields.NAME to name,
                ChildFields.DOB to dob,
                ChildFields.CLASS_OVERRIDE to deliberate,
                ChildFields.CHILD_CLASS to (deliberate ?: AgeBanding.classForDob(dob)),
                ChildFields.CLASS_SOURCE to
                    if (deliberate != null) ChildFields.SOURCE_MANUAL else ChildFields.SOURCE_AUTO,
                ChildFields.ALLERGIES to allergies,
                ChildFields.NOTES to notes
            )
        ).addOnFailureListener { e ->
            Log.e(TAG, "child update rejected: ${e.message}", e)
            writeErrors.value = e.message ?: "The change was rejected by the server"
        }
    }

    /**
     * Removes a child from the roster.
     *
     * Refused while they are checked in — a child inside the building must be collected by a
     * person, not by an edit, and deleting the row would strand their wristband marked as out
     * with nobody to return it. Their attendance history is untouched: the rules forbid clients
     * deleting it, and a safeguarding record outlives the roster entry it points at.
     */
    suspend fun deleteChild(childId: String): CheckOutResult {
        val child = getChild(childId) ?: return CheckOutResult.Failure("That child is not on file")
        if (child.checkedIn) {
            return CheckOutResult.Failure(
                "${child.name} is checked in. Collect them before removing the record."
            )
        }
        children.document(childId).delete()
        return CheckOutResult.Success(childrenCheckedOut = 0, tagsReturned = emptyList())
    }

    /** Removes a whole family. Same rule: nobody may be inside the building. */
    suspend fun deleteFamily(parentId: String): CheckOutResult {
        val kids = getChildrenOfParent(parentId)
        val inside = kids.filter { it.checkedIn }
        if (inside.isNotEmpty()) {
            return CheckOutResult.Failure(
                "${inside.joinToString { it.name }} still checked in — collect them first"
            )
        }

        val batch = db.batch()
        kids.forEach { batch.delete(children.document(it.childId)) }
        batch.delete(parents.document(parentId))
        batch.commitLocally()
        return CheckOutResult.Success(childrenCheckedOut = 0, tagsReturned = emptyList())
    }

    // ------------------------------------------------------------- classrooms

    /**
     * Gives every legacy child document an explicit class provenance, once.
     *
     * Before [Child.classSource] existed there was no way to tell a room that had been typed in
     * on purpose from one that had merely been auto-filled and then gone stale. Now that
     * [Child.room] derives from the date of birth, that distinction decides whether a child
     * stays where somebody put them or gets moved by the banding — so it has to be settled
     * before the derived room starts being believed, not after.
     *
     * The reading is conservative: a stored room that disagrees with the age band is assumed to
     * be deliberate and is preserved as a real override. That can over-preserve — a child who
     * simply had a birthday looks identical to one who was kept back — so the promotions screen
     * exists to let the desk see and clear those. Over-preserving is recoverable in one tap;
     * silently moving a child is not.
     *
     * Idempotent, and therefore safe on every launch: it only ever touches documents whose
     * provenance is still blank, and after one pass none are.
     *
     * Filtered in memory rather than with `whereEqualTo(classSource, "")`, which looks
     * equivalent and is not: a Firestore equality filter only matches documents that *contain*
     * the field, and a document written before the field existed does not contain it. The query
     * form therefore matched nothing at all, and the one set of documents this migration exists
     * for — the legacy ones — were precisely the ones it skipped. Reading the collection is what
     * every other screen here does anyway (see SCHEMA.md, *Search is client-side*), and the
     * model maps an absent field to "" for free.
     */
    suspend fun reconcileClassrooms(): Int {
        val all = children.get().await().toObjects(Child::class.java)
        val stale = all.filter { it.classSource.isBlank() }
        Log.i(TAG, "class reconcile: ${stale.size} of ${all.size} child(ren) lack provenance")
        if (stale.isEmpty()) return 0

        stale.chunked(BATCH_LIMIT).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { child ->
                val band = AgeBanding.classForDob(child.dob)
                val deliberate = child.childClass.isNotBlank() && child.childClass != band
                batch.update(
                    children.document(child.childId),
                    if (deliberate) mapOf(
                        ChildFields.CLASS_OVERRIDE to child.childClass,
                        ChildFields.CLASS_SOURCE to ChildFields.SOURCE_MANUAL
                    ) else mapOf(
                        ChildFields.CLASS_SOURCE to ChildFields.SOURCE_AUTO
                    )
                )
            }
            batch.commitLocally()
        }
        Log.i(TAG, "class provenance backfilled for ${stale.size} child(ren)")
        return stale.size
    }

    /**
     * Children whose stored room has fallen behind the room they are actually in.
     *
     * This is promotion Sunday as the church already runs it: everybody who has aged out of
     * their room moves up on one chosen day, not silently on whatever Sunday follows their
     * birthday. Check-in and the register already use [Child.room], so nobody is ever hidden
     * while this list is outstanding — applying it only brings the stored copy level.
     */
    val pendingPromotions: Flow<List<Child>> =
        allChildren.map { list -> list.filter { it.needsPromotion } }

    /** Writes the moves above. Returns how many children changed room. */
    suspend fun applyPromotions(): Int {
        val moving = children.get().await().toObjects(Child::class.java)
            .filter { it.needsPromotion }
            .ifEmpty { return 0 }

        moving.chunked(BATCH_LIMIT).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { child ->
                batch.update(
                    children.document(child.childId),
                    mapOf(ChildFields.CHILD_CLASS to child.room)
                )
            }
            batch.commitLocally()
        }
        return moving.size
    }

    /**
     * Moves every child out of [room] and into [into], for a room being renamed or retired.
     *
     * Only children actually pinned to the old room move: a child who is merely passing through
     * it because of their age follows the banding on their own, and rewriting their override
     * would pin them somewhere they were never meant to stay.
     */
    suspend fun reassignRoom(room: String, into: String?): Int {
        val affected = children.get().await().toObjects(Child::class.java)
            .filter { it.classOverride == room || it.childClass == room }
            .ifEmpty { return 0 }

        affected.chunked(BATCH_LIMIT).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { child ->
                val pinned = child.classOverride == room
                val target = into ?: AgeBanding.classForDob(child.dob)
                batch.update(
                    children.document(child.childId),
                    buildMap<String, Any?> {
                        put(ChildFields.CHILD_CLASS, target)
                        if (pinned) {
                            put(ChildFields.CLASS_OVERRIDE, into)
                            put(
                                ChildFields.CLASS_SOURCE,
                                if (into == null) ChildFields.SOURCE_AUTO
                                else ChildFields.SOURCE_MANUAL
                            )
                        }
                    }
                )
            }
            batch.commitLocally()
        }
        return affected.size
    }

    /** How many children are pinned to or sitting in [room] — what a room delete would disturb. */
    suspend fun childrenInRoom(room: String): Int =
        children.get().await().toObjects(Child::class.java).count { it.room == room }

    // -------------------------------------------------------------------- tags

    val allTags: Flow<List<NfcTag>> =
        if (firestore == null) flowOf(emptyList())
        else tags.asFlow<NfcTag>().emptyOnError(TAG, emptyList()) { writeErrors.value = it }

    val activeAssignmentCount: Flow<Int> =
        allTags.map { list -> list.count { !it.isAvailable } }

    /** The pool as the tag screen sees it: every tag we know about, plus its current holder. */
    val tagPool: Flow<List<TagPoolItem>> =
        combine(allTags, allChildren) { tagList, childList ->
            val childrenById = childList.associateBy { it.childId }
            tagList.map { tag ->
                val child = tag.heldByChildId?.let { childrenById[it] }
                val holder = when {
                    tag.isAvailable -> null
                    child != null -> "${child.name} (${child.parentName})"
                    else -> childList.firstOrNull { it.parentId == tag.heldByParentId }
                        ?.parentName ?: "a family"
                }
                TagPoolItem(tag = tag, heldBy = holder, assignedAt = tag.assignedAt)
            }.sortedWith(compareBy({ it.isAvailable }, { it.tagId }))
        }

    suspend fun getByTagId(tagId: String): NfcTag? =
        tags.document(tagId).get().await().toObject(NfcTag::class.java)

    suspend fun getActiveWristbandFor(childId: String): String? =
        getChild(childId)?.activeWristbandId

    suspend fun getActiveFobFor(parentId: String): String? =
        tags.whereEqualTo(TagFields.HELD_BY_PARENT_ID, parentId)
            .whereEqualTo(TagFields.HELD_BY_CHILD_ID, null)
            .limit(1).get().await()
            .toObjects(NfcTag::class.java).firstOrNull()?.tagId

    /** Work out who, if anyone, is currently holding this piece of hardware. */
    suspend fun resolveTag(tagId: String): TagResolution {
        val tag = getByTagId(tagId) ?: return TagResolution.Available(tagId, null)
        val parentId = tag.heldByParentId ?: return TagResolution.Available(tagId, tag)
        val parent = getParent(parentId) ?: return TagResolution.Available(tagId, tag)

        val childId = tag.heldByChildId
        return if (childId == null) {
            TagResolution.Fob(
                parent = parent,
                checkedInChildren = getChildrenOfParent(parentId).filter { it.checkedIn },
                tag = tag
            )
        } else {
            val child = getChild(childId) ?: return TagResolution.Available(tagId, tag)
            TagResolution.Wristband(child = child, parent = parent, tag = tag)
        }
    }

    // ---------------------------------------------------------------- check-in

    /**
     * Hands the family a fob and each present child a wristband, for today only.
     *
     * Every tag is read first and rejected if it is out with someone else. That read is not a
     * transaction — deliberately, so check-in still works with no signal — but a physical tag
     * cannot be in two rooms at once, so the hardware itself is the real mutex.
     */
    suspend fun checkInFamily(
        parentId: String,
        fobTagId: String,
        slots: List<CheckInSlot>
    ): CheckInResult {
        val present = slots.filter { it.present && !it.alreadyCheckedIn }
        if (present.isEmpty()) return CheckInResult.Failure("Select at least one child to check in")
        if (present.any { it.wristbandId.isNullOrBlank() }) {
            return CheckInResult.Failure("Scan a wristband for every child being checked in")
        }

        val wristbandIds = present.mapNotNull { it.wristbandId }
        if (wristbandIds.distinct().size != wristbandIds.size) {
            return CheckInResult.Failure("The same wristband was scanned for two children")
        }
        if (wristbandIds.contains(fobTagId)) {
            return CheckInResult.Failure("That tag is already being used as the family fob")
        }

        // One read per tag, kept: it decides both whether the tag is free and whether the pool
        // has ever seen it before, and firstSeen must only be stamped on a genuinely new tag.
        val unknownToThePool = mutableSetOf<String>()
        for (tagId in wristbandIds + fobTagId) {
            val existing = getByTagId(tagId)
            if (existing == null) unknownToThePool += tagId
            if (existing != null && !existing.isAvailable && existing.heldByParentId != parentId) {
                val holder = getParent(existing.heldByParentId.orEmpty())?.name ?: "another family"
                return CheckInResult.Failure(
                    "Tag ${tagId.takeLast(6)} is still out with $holder. Return it first."
                )
            }
        }

        val parent = getParent(parentId) ?: return CheckInResult.Failure("Family not found")
        val now = System.currentTimeMillis()
        val batch = db.batch()

        // Release whatever fob they held, then loan the scanned one.
        getActiveFobFor(parentId)?.takeIf { it != fobTagId }?.let { old ->
            batch.update(tags.document(old), releaseFields(now))
        }
        batch.set(
            tags.document(fobTagId),
            claim(TagType.FOB, parentId, null, now, isNew = fobTagId in unknownToThePool),
            SetOptions.merge()
        )
        batch.set(assignments.document(), assignmentOf(fobTagId, TagType.FOB, parentId, null, now))

        present.forEach { slot ->
            val wristbandId = slot.wristbandId!!
            batch.set(
                tags.document(wristbandId),
                claim(
                    TagType.WRISTBAND, parentId, slot.child.childId, now,
                    isNew = wristbandId in unknownToThePool
                ),
                SetOptions.merge()
            )
            batch.set(
                assignments.document(),
                assignmentOf(wristbandId, TagType.WRISTBAND, parentId, slot.child.childId, now)
            )
            batch.update(
                children.document(slot.child.childId),
                mapOf(
                    ChildFields.IS_CHECKED_IN to true,
                    ChildFields.LAST_CHECK_IN to now,
                    ChildFields.ACTIVE_WRISTBAND_ID to wristbandId
                )
            )
            batch.set(
                attendance.document(),
                Attendance(
                    childId = slot.child.childId,
                    childName = slot.child.name,
                    className = slot.child.room,
                    parentId = parentId,
                    parentName = parent.name,
                    sessionDate = today(),
                    checkInTime = now,
                    wristbandId = wristbandId,
                    fobId = fobTagId,
                    checkedInByUid = uid
                )
            )
        }

        batch.commitLocally()
        return CheckInResult.Success(childrenCheckedIn = present.size, fobId = fobTagId)
    }

    /**
     * The fields that change when a tag goes out on loan — and only those.
     *
     * Written with [SetOptions.merge] because a plain `set` replaces the whole document: it wiped
     * the tag's [NfcTag.label] and re-stamped `firstSeen` on every single check-in, so a fob the
     * church had owned for a year looked like it had joined the pool that morning. Merging keeps
     * everything this map does not mention, which is the point — the loan is a partial update,
     * not a new tag.
     */
    private fun claim(
        type: TagType,
        parentId: String,
        childId: String?,
        now: Long,
        isNew: Boolean
    ): Map<String, Any?> = buildMap {
        put(TagFields.TAG_TYPE, type.name)
        put(TagFields.HELD_BY_PARENT_ID, parentId)
        put(TagFields.HELD_BY_CHILD_ID, childId)
        put(TagFields.ASSIGNED_AT, now)
        put(TagFields.LAST_USED, now)
        // The day this piece of hardware joined the pool, set once and never rewritten.
        if (isNew) put(TagFields.FIRST_SEEN, now)
    }

    private fun releaseFields(now: Long) = mapOf(
        TagFields.HELD_BY_PARENT_ID to null,
        TagFields.HELD_BY_CHILD_ID to null,
        TagFields.ASSIGNED_AT to null,
        TagFields.LAST_USED to now
    )

    private fun assignmentOf(
        tagId: String,
        type: TagType,
        parentId: String,
        childId: String?,
        now: Long
    ) = TagAssignment(
        tagId = tagId,
        tagType = type.name,
        parentId = parentId,
        childId = childId,
        assignedAt = now,
        assignedByUid = uid
    )

    // --------------------------------------------------------------- check-out

    /**
     * Releases the children's wristbands and, once the family has nobody left inside, their fob.
     * Every released tag is available to the next family immediately.
     */
    suspend fun checkOutChildren(
        parentId: String,
        childIds: List<String>,
        collectedByName: String? = null
    ): CheckOutResult {
        if (childIds.isEmpty()) return CheckOutResult.Failure("Select at least one child")

        val now = System.currentTimeMillis()
        val returned = mutableListOf<String>()
        val batch = db.batch()

        childIds.forEach { childId ->
            val child = getChild(childId) ?: return@forEach
            child.activeWristbandId?.let { band ->
                returned += band
                batch.update(tags.document(band), releaseFields(now))
            }
            closeAssignments(batch, childId = childId, now = now)
            batch.update(
                children.document(childId),
                mapOf(
                    ChildFields.IS_CHECKED_IN to false,
                    ChildFields.ACTIVE_WRISTBAND_ID to null
                )
            )
            closeAttendance(batch, childId, now, collectedByName)
        }

        val remaining = getChildrenOfParent(parentId)
            .count { it.checkedIn && it.childId !in childIds }

        var fobReturned = false
        if (remaining == 0) {
            getActiveFobFor(parentId)?.let { fob ->
                returned += fob
                fobReturned = true
                batch.update(tags.document(fob), releaseFields(now))
                closeAssignments(batch, tagId = fob, now = now)
            }
        }

        batch.commitLocally()
        return CheckOutResult.Success(
            childrenCheckedOut = childIds.size,
            tagsReturned = returned,
            remainingInside = remaining,
            fobReturned = fobReturned
        )
    }

    private suspend fun closeAssignments(
        batch: com.google.firebase.firestore.WriteBatch,
        childId: String? = null,
        tagId: String? = null,
        now: Long
    ) {
        var query: Query = assignments.whereEqualTo(Assignment.RETURNED_AT, null)
        childId?.let { query = query.whereEqualTo(Assignment.CHILD_ID, it) }
        tagId?.let { query = query.whereEqualTo(Assignment.TAG_ID, it) }

        query.get().await().documents.forEach { doc ->
            batch.update(
                doc.reference,
                mapOf(Assignment.RETURNED_AT to now, "returnedByUid" to uid)
            )
        }
    }

    /**
     * Closes the open attendance rows for a child.
     *
     * [collectedByName] is who physically took them, and [bulk] marks the case where nobody
     * did — an end-of-session sweep. The two must stay distinguishable in the record: a row
     * closed by the sweep looks exactly like a real collection otherwise, and a safeguarding
     * review reading it back would conclude a child was handed over when in truth the desk
     * simply cleared the board.
     */
    private suspend fun closeAttendance(
        batch: com.google.firebase.firestore.WriteBatch,
        childId: String,
        now: Long,
        collectedByName: String? = null,
        bulk: Boolean = false
    ) {
        attendance
            .whereEqualTo(AttendanceFields.CHILD_ID, childId)
            .whereEqualTo(AttendanceFields.CHECK_OUT_TIME, null)
            .get().await().documents.forEach { doc ->
                batch.update(
                    doc.reference,
                    buildMap<String, Any?> {
                        put(AttendanceFields.CHECK_OUT_TIME, now)
                        put(AttendanceFields.CHECKED_OUT_BY_UID, uid)
                        put(AttendanceFields.CLOSED_IN_BULK, bulk)
                        collectedByName?.takeIf { it.isNotBlank() }
                            ?.let { put(AttendanceFields.COLLECTED_BY_NAME, it) }
                    }
                )
            }
    }

    // ----------------------------------------------------------------- returns

    /** Manual scan-back at the return station. */
    suspend fun returnTag(tagId: String): CheckOutResult {
        val tag = getByTagId(tagId)
            ?: return CheckOutResult.Failure("Tag ${tagId.takeLast(6)} is not in the pool")
        if (tag.isAvailable) {
            return CheckOutResult.Failure("Tag ${tagId.takeLast(6)} is already available")
        }

        val parentId = tag.heldByParentId.orEmpty()
        tag.heldByChildId?.let { return checkOutChildren(parentId, listOf(it)) }

        // A bare fob: only hand it back once nobody from that family is still inside.
        val stillInside = getChildrenOfParent(parentId).count { it.checkedIn }
        if (stillInside > 0) {
            return CheckOutResult.Failure(
                "$stillInside child(ren) still in class — collect them before returning the fob"
            )
        }

        val now = System.currentTimeMillis()
        val batch = db.batch()
        batch.update(tags.document(tagId), releaseFields(now))
        closeAssignments(batch, tagId = tagId, now = now)
        batch.commitLocally()

        return CheckOutResult.Success(0, listOf(tagId), remainingInside = 0, fobReturned = true)
    }

    /** End of day: everything still out goes back in the box. */
    suspend fun releaseAllTags(): Int {
        val now = System.currentTimeMillis()
        val out = tags.whereNotEqualTo(TagFields.HELD_BY_PARENT_ID, null).get().await()
            .toObjects(NfcTag::class.java)
        if (out.isEmpty()) return 0

        val batch = db.batch()
        out.forEach { tag ->
            batch.update(tags.document(tag.tagId), releaseFields(now))
            closeAssignments(batch, tagId = tag.tagId, now = now)
            tag.heldByChildId?.let { childId ->
                batch.update(
                    children.document(childId),
                    mapOf(
                        ChildFields.IS_CHECKED_IN to false,
                        ChildFields.ACTIVE_WRISTBAND_ID to null
                    )
                )
                closeAttendance(batch, childId, now, bulk = true)
            }
        }
        batch.commitLocally()
        return out.size
    }

    // -------------------------------------------------------------- attendance

    fun getTodaysAttendance(): Flow<List<Attendance>> =
        if (firestore == null) flowOf(emptyList())
        else attendance
            .whereEqualTo(AttendanceFields.SESSION_DATE, today())
            .asFlow<Attendance>()
            .emptyOnError(TAG, emptyList()) { writeErrors.value = it }
            .map { list -> list.sortedByDescending { it.checkInTime } }

    /**
     * Every record between two `yyyy-MM-dd` dates inclusive.
     *
     * The dates compare as strings, which is the whole reason `sessionDate` is stored in that
     * format: an inclusive range over one field needs no composite index and no timestamp
     * arithmetic, and it sorts correctly by accident of the format rather than by effort.
     */
    fun getAttendanceBetween(from: String, to: String): Flow<List<Attendance>> =
        if (firestore == null) flowOf(emptyList())
        else attendance
            .whereGreaterThanOrEqualTo(AttendanceFields.SESSION_DATE, from)
            .whereLessThanOrEqualTo(AttendanceFields.SESSION_DATE, to)
            .asFlow<Attendance>()
            .emptyOnError(TAG, emptyList()) { writeErrors.value = it }
            .map { list -> list.sortedWith(compareByDescending<Attendance> { it.sessionDate }
                .thenByDescending { it.checkInTime }) }

    /** Children still marked inside, for the end-of-session sweep to warn about. */
    suspend fun stillInside(): List<Child> =
        children.whereEqualTo(ChildFields.IS_CHECKED_IN, true).get().await()
            .toObjects(Child::class.java)

    // ----------------------------------------------------------------- demo data

    /**
     * Removes exactly what [com.mw.churchattendance.data.seed.DemoDataSeeder] put in.
     *
     * Seeded rows carry a `demo` flag for this reason alone. Matching on the seeder's name list
     * instead would delete a real family who happened to share a name with one of them, which is
     * precisely the kind of mistake a church database should not be able to make.
     */
    suspend fun wipeDemoData(): Int {
        val demoParents = parents.whereEqualTo(ParentFields.DEMO, true).get().await()
            .toObjects(Parent::class.java)
        val demoChildren = children.whereEqualTo(ChildFields.DEMO, true).get().await()
            .toObjects(Child::class.java)

        val inside = demoChildren.count { it.checkedIn }
        if (inside > 0) {
            Log.w(TAG, "wiping demo data with $inside demo child(ren) still checked in")
        }

        val refs = demoChildren.map { children.document(it.childId) } +
            demoParents.map { parents.document(it.parentId) }
        if (refs.isEmpty()) return 0

        refs.chunked(BATCH_LIMIT).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { batch.delete(it) }
            batch.commitLocally()
        }
        return demoChildren.size + demoParents.size
    }

    private companion object {
        const val TAG = "TAG_REPO"

        /**
         * Firestore caps a batch at 500 writes. A few hundred children is under it today, but a
         * reconcile or a promotion touches every document at once, so anything collection-wide
         * chunks rather than trusting the roster to stay small.
         */
        const val BATCH_LIMIT = 500
    }
}
