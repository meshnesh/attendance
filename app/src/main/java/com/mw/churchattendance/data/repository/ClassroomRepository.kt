package com.mw.churchattendance.data.repository

import android.content.Context
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.mw.churchattendance.data.model.Classroom
import com.mw.churchattendance.data.remote.FirestoreSchema.Classroom as ClassroomFields
import com.mw.churchattendance.data.remote.FirestoreSchema.Collections
import com.mw.churchattendance.data.remote.asFlow
import com.mw.churchattendance.data.remote.emptyOnError
import com.mw.churchattendance.util.AgeBanding
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The rooms, and which one this particular phone is standing in.
 *
 * Those are two different kinds of state and they are deliberately stored differently. The list
 * of rooms is shared: every device sees the same one, so it lives in Firestore. Which room a
 * phone is in is a property of the phone, not of the church — the crèche handset stays the
 * crèche handset across restarts and sign-outs — so it lives in SharedPreferences and never
 * syncs anywhere.
 *
 * A null selection means "all rooms", which is what the front desk wants: it checks whole
 * families in across every room at once, and must never be narrowed to one of them.
 */
@Singleton
class ClassroomRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val firestore: FirebaseFirestore?,
    // Renaming or retiring a room has to move the children in it, and children belong to
    // TagRepository. The dependency only goes this way, so there is no cycle.
    private val tagRepository: TagRepository
) {

    private companion object {
        const val TAG = "CLASSROOM"
        const val PREFS = "device_room"
        const val KEY_ROOM = "selected_room"
    }

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private val _selectedRoom = MutableStateFlow(prefs.getString(KEY_ROOM, null))

    /**
     * The room this device is serving, or null for "all rooms".
     *
     * Everything downstream filters on this, so it is read far more often than it is written —
     * hence a StateFlow seeded from disk rather than a preference read per screen.
     */
    val selectedRoom: StateFlow<String?> = _selectedRoom.asStateFlow()

    val allClassrooms: Flow<List<Classroom>> =
        if (firestore == null) flowOf(emptyList())
        else firestore.collection(Collections.CLASSROOMS)
            .orderBy(ClassroomFields.SORT_ORDER, Query.Direction.ASCENDING)
            .asFlow<Classroom>()
            // Until the rules naming /classrooms are published this listener is denied, and an
            // uncaught denial used to kill the app the moment anyone opened the picker.
            .emptyOnError(TAG, emptyList())

    fun selectRoom(name: String?) {
        _selectedRoom.value = name
        prefs.edit().apply {
            if (name == null) remove(KEY_ROOM) else putString(KEY_ROOM, name)
        }.apply()
    }

    /**
     * Creates the standard rooms the first time anybody opens the picker.
     *
     * Seeded from [AgeBanding.CLASSROOMS] rather than typed into the console, because that is
     * the same list the age banding assigns children to. Writing them as a batch keyed by name
     * makes this safe to run on every device: a second phone re-writes the same six documents
     * instead of creating six more.
     */
    suspend fun seedIfEmpty() {
        val db = firestore ?: return
        val rooms = db.collection(Collections.CLASSROOMS)

        if (rooms.limit(1).get().await().size() > 0) return

        val batch = db.batch()
        AgeBanding.CLASSROOMS.forEachIndexed { index, name ->
            batch.set(rooms.document(name), Classroom(name = name, sortOrder = index))
        }
        batch.commit().addOnFailureListener {
            Log.w(TAG, "could not seed classrooms: ${it.message}")
        }
    }

    // ------------------------------------------------------------------ admin

    /**
     * Adds a room.
     *
     * Because the name is the document id, writing an existing name is an overwrite rather than
     * a duplicate — which is the property that makes the seed safe to re-run, and makes this
     * safe to call twice from two handsets. It does mean [sortOrder] has to be worked out from
     * what is already there, so a new room lands at the end rather than on top of another.
     *
     * No fan-out is needed: a room with nobody in it disturbs nothing.
     */
    suspend fun addRoom(name: String): RoomResult {
        val db = firestore ?: return RoomResult.Failure("Firebase is not set up on this build")
        val clean = name.trim()
        if (clean.isBlank()) return RoomResult.Failure("Give the room a name")

        val rooms = db.collection(Collections.CLASSROOMS)
        if (rooms.document(clean).get().await().exists()) {
            return RoomResult.Failure("There is already a room called $clean")
        }

        val last = rooms.orderBy(ClassroomFields.SORT_ORDER, Query.Direction.DESCENDING)
            .limit(1).get().await().toObjects(Classroom::class.java).firstOrNull()

        rooms.document(clean).set(Classroom(name = clean, sortOrder = (last?.sortOrder ?: -1) + 1))
        return RoomResult.Success(clean, childrenMoved = 0)
    }

    /**
     * Renames a room, which is a move rather than an edit.
     *
     * The name is the key, so there is no field to change — the old document is replaced by a
     * new one and everything pointing at the old name has to follow. Order matters and is
     * deliberate: create, then move the children, then delete. Every intermediate state leaves
     * the children somewhere a handset can select, which is the one thing that must stay true
     * if the run is interrupted. Deleting first would strand them in a room that no longer
     * exists and hide them from every screen.
     *
     * Historic attendance is left alone. `Attendance.className` is a snapshot of the room a
     * child was in that day, not a reference to this collection — rewriting it would falsify
     * last month's register to match this month's signage.
     */
    suspend fun renameRoom(from: String, to: String): RoomResult {
        val db = firestore ?: return RoomResult.Failure("Firebase is not set up on this build")
        val target = to.trim()
        if (target.isBlank()) return RoomResult.Failure("Give the room a name")
        if (target == from) return RoomResult.Success(from, childrenMoved = 0)

        val rooms = db.collection(Collections.CLASSROOMS)
        if (rooms.document(target).get().await().exists()) {
            return RoomResult.Failure("There is already a room called $target")
        }

        val existing = rooms.document(from).get().await().toObject(Classroom::class.java)
        rooms.document(target).set(Classroom(name = target, sortOrder = existing?.sortOrder ?: 0))

        val moved = tagRepository.reassignRoom(from, into = target)

        rooms.document(from).delete()
        if (selectedRoom.value == from) selectRoom(target)

        return RoomResult.Success(target, childrenMoved = moved)
    }

    /**
     * Retires a room.
     *
     * Children pinned to it are released back to their age band rather than deleted or left
     * pointing at nothing — a room going away is an administrative act and must not make a
     * child disappear from every handset in the building.
     *
     * Refused while anybody in the room is checked in: they are physically in that room right
     * now, and moving them on a screen while a helper is watching the door is how a child gets
     * collected from a room nobody is looking at.
     */
    suspend fun deleteRoom(name: String): RoomResult {
        val db = firestore ?: return RoomResult.Failure("Firebase is not set up on this build")

        val inside = tagRepository.stillInside().count { it.room == name }
        if (inside > 0) {
            return RoomResult.Failure(
                "$inside child(ren) are checked into $name — collect them before removing it"
            )
        }
        if (AgeBanding.CLASSROOMS.contains(name)) {
            return RoomResult.Failure(
                "$name is one of the age bands children are sorted into automatically. " +
                    "Removing it would leave nowhere for that age to go."
            )
        }

        val moved = tagRepository.reassignRoom(name, into = null)
        db.collection(Collections.CLASSROOMS).document(name).delete()
        if (selectedRoom.value == name) selectRoom(null)

        return RoomResult.Success(name, childrenMoved = moved)
    }
}

sealed class RoomResult {
    data class Success(val room: String, val childrenMoved: Int) : RoomResult()
    data class Failure(val message: String) : RoomResult()
}
