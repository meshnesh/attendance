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
import com.mw.churchattendance.data.remote.FirestoreSchema.Tag as TagFields
import com.mw.churchattendance.data.remote.FirestoreSnapshot
import com.mw.churchattendance.data.remote.asFlow
import com.mw.churchattendance.data.remote.asSnapshotFlow
import com.mw.churchattendance.data.remote.emptyOnError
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
            batch.set(
                children.document(),
                child.copy(
                    parentId = parentId,
                    parentName = parent.name,
                    parentPhone = parent.phone,
                    createdAt = now
                )
            )
        }
        batch.commitLocally()
        return parentId
    }

    /** Parent name/phone are denormalised onto children, so a rename has to fan out. */
    suspend fun renameParent(parentId: String, name: String, phone: String) {
        val batch = db.batch()
        batch.update(parents.document(parentId), mapOf("name" to name, "phone" to phone))
        getChildrenOfParent(parentId).forEach {
            batch.update(
                children.document(it.childId),
                mapOf("parentName" to name, "parentPhone" to phone)
            )
        }
        batch.commitLocally()
    }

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
                    className = slot.child.childClass,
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
    suspend fun checkOutChildren(parentId: String, childIds: List<String>): CheckOutResult {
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
            closeAttendance(batch, childId, now)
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

    private suspend fun closeAttendance(
        batch: com.google.firebase.firestore.WriteBatch,
        childId: String,
        now: Long
    ) {
        attendance
            .whereEqualTo(AttendanceFields.CHILD_ID, childId)
            .whereEqualTo(AttendanceFields.CHECK_OUT_TIME, null)
            .get().await().documents.forEach { doc ->
                batch.update(
                    doc.reference,
                    mapOf(
                        AttendanceFields.CHECK_OUT_TIME to now,
                        "checkedOutByUid" to uid
                    )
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
                closeAttendance(batch, childId, now)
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

    fun getPastAttendance(): Flow<List<Attendance>> =
        if (firestore == null) flowOf(emptyList())
        else attendance
            .orderBy(AttendanceFields.CHECK_IN_TIME, Query.Direction.DESCENDING)
            .limit(500)
            .asFlow<Attendance>()
            .emptyOnError(TAG, emptyList()) { writeErrors.value = it }
            .map { list -> list.filter { it.sessionDate != today() } }

    private companion object {
        const val TAG = "TAG_REPO"
    }
}
