package com.mw.churchattendance

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import kotlinx.coroutines.tasks.await

/**
 * Points the Firestore SDK at the local emulator, once per process.
 *
 * Once, because `useEmulator` throws `IllegalStateException` the moment the client has been
 * initialized — and every test class in this module shares one process and one
 * `FirebaseFirestore` instance. Two classes each doing their own `@BeforeClass` setup worked
 * fine in isolation and blew up the second class to run as soon as there was more than one,
 * which is exactly the kind of failure that only appears once a suite grows.
 *
 *   ./gradlew :app:connectedDebugAndroidTest
 *
 * The emulator has to be listening on 8080 first. On a physical device, forward the port rather
 * than hunting for the host's LAN address:
 *
 *   adb reverse tcp:8080 tcp:8080
 */
object FirestoreEmulator {

    private const val HOST = "127.0.0.1"
    private const val PORT = 8080

    private var configured = false

    @Synchronized
    fun connect(): FirebaseFirestore {
        val context = ApplicationProvider.getApplicationContext<Context>()
        FirebaseApp.initializeApp(context)

        val db = FirebaseFirestore.getInstance()
        if (!configured) {
            db.useEmulator(HOST, PORT)
            // Memory-only, so no test inherits a cache another one left behind. The app itself
            // does the opposite — see FirebaseModule, which pins an unlimited persistent cache
            // precisely so a room with no signal keeps working.
            db.firestoreSettings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                .build()
            configured = true
        }
        return db
    }

    /** Empties every collection the repository writes to, so each test starts from nothing. */
    suspend fun clear(db: FirebaseFirestore) {
        listOf("parents", "children", "tags", "tagAssignments", "attendance", "classrooms")
            .forEach { name ->
                db.collection(name).get().await().documents
                    .forEach { it.reference.delete().await() }
            }
    }
}
