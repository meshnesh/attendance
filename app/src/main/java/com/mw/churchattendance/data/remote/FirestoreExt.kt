package com.mw.churchattendance.data.remote

import android.util.Log
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * A query result together with what Firestore knows about how it was delivered.
 *
 * [pendingWrites] counts documents this device has written but the backend has not acknowledged;
 * [fromCache] is true while Firestore is answering entirely from its local store, which in
 * practice means the phone has no usable connection.
 */
data class FirestoreSnapshot<T>(
    val items: List<T>,
    val pendingWrites: Int,
    val fromCache: Boolean
)

/**
 * Turns a Firestore query into a Flow that keeps emitting as the backend changes, carrying the
 * snapshot metadata along with the documents.
 *
 * This is what makes one phone per classroom work: the crèche desk re-renders when the Teen
 * room writes, without polling.
 *
 * MetadataChanges.INCLUDE is deliberate. Without it the listener stays silent when a queued
 * write is finally acknowledged — the document has not changed, only its metadata — so nothing
 * downstream could ever observe the outbox draining.
 *
 * Errors close the flow rather than being swallowed, so a caller can react to permission or
 * connectivity problems instead of silently showing a stale list.
 */
inline fun <reified T : Any> Query.asSnapshotFlow(): Flow<FirestoreSnapshot<T>> = callbackFlow {
    val registration = addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
        if (error != null) {
            close(error)
            return@addSnapshotListener
        }
        if (snapshot != null) {
            trySend(
                FirestoreSnapshot(
                    items = snapshot.documents.mapNotNull { it.toObject(T::class.java) },
                    pendingWrites = snapshot.documents.count { it.metadata.hasPendingWrites() },
                    fromCache = snapshot.metadata.isFromCache
                )
            )
        }
    }
    awaitClose { registration.remove() }
}

/**
 * The documents alone, for screens that only render data.
 *
 * Acknowledging a pending write moves the metadata but not the document, so distinctUntilChanged
 * absorbs those emissions rather than letting every sync re-render a list that has not moved.
 */
inline fun <reified T : Any> Query.asFlow(): Flow<List<T>> =
    asSnapshotFlow<T>().map { it.items }.distinctUntilChanged()

/**
 * Degrades a failed listener to an empty result instead of taking the app down.
 *
 * [asSnapshotFlow] closes on error by design, so a caller *can* react — but an uncaught close
 * propagates, and a Firestore listener fails for reasons that have nothing to do with the person
 * holding the phone: rules republished mid-service, an index still building, an account revoked.
 * None of those are worth crashing a check-in desk over. Log it, hand it to [onError] so the
 * desk can be told, and carry on with nothing.
 *
 * This is the reaction nearly every screen wants, which is why it lives here rather than being
 * re-derived at each collector.
 */
fun <T> Flow<T>.emptyOnError(tag: String, empty: T, onError: (String) -> Unit = {}): Flow<T> =
    catch { e ->
        Log.e(tag, "Firestore listener failed: ${e.message}", e)
        onError(e.message ?: "Could not read from the server")
        emit(empty)
    }
