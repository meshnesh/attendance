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
import com.mw.churchattendance.util.UtilsMethods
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
    private val firestore: FirebaseFirestore?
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
     * Seeded from [UtilsMethods.CLASSROOMS] rather than typed into the console, because that is
     * the same list the age banding assigns children to. Writing them as a batch keyed by name
     * makes this safe to run on every device: a second phone re-writes the same six documents
     * instead of creating six more.
     */
    suspend fun seedIfEmpty() {
        val db = firestore ?: return
        val rooms = db.collection(Collections.CLASSROOMS)

        if (rooms.limit(1).get().await().size() > 0) return

        val batch = db.batch()
        UtilsMethods.CLASSROOMS.forEachIndexed { index, name ->
            batch.set(rooms.document(name), Classroom(name = name, sortOrder = index))
        }
        batch.commit().addOnFailureListener {
            Log.w(TAG, "could not seed classrooms: ${it.message}")
        }
    }
}
