package com.mw.churchattendance.di

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.mw.churchattendance.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object FirebaseModule {

    private const val TAG = "FIRESTORE"

    /**
     * Which Firestore database to talk to.
     *
     * This project's database was created as a *named* database called "default" rather than
     * Firestore's sentinel "(default)". They read the same in the console but are different
     * databases, and `FirebaseFirestore.getInstance()` with no argument goes to the sentinel —
     * which does not exist here, and surfaces as a misleading "client is offline".
     *
     * Set this to null to use the sentinel "(default)" instead.
     */
    private val DATABASE_ID: String? = "default"

    @Provides
    @Singleton
    fun provideFirebaseAuth(): FirebaseAuth? =
        if (BuildConfig.HAS_FIREBASE) FirebaseAuth.getInstance() else null

    @Provides
    @Singleton
    fun provideFirestore(): FirebaseFirestore? {
        if (!BuildConfig.HAS_FIREBASE) return null

        val db = when (val id = DATABASE_ID) {
            null -> FirebaseFirestore.getInstance()
            else -> FirebaseFirestore.getInstance(id)
        }

        // Offline persistence is already the Android default, but the default cache is a 100MB
        // LRU that is free to evict — and this app's offline story is the whole point: a room
        // with no signal must still be able to look up a family and check a child in. Say it
        // explicitly so it cannot be lost to a future default change, and lift the cap. The
        // entire dataset is a few hundred children; there is nothing here worth evicting.
        //
        // Settings are rejected once the instance has been used, so this provider must stay the
        // only place that reaches for Firestore. If that ever stops being true, log it loudly
        // rather than taking the app down at launch.
        runCatching {
            db.firestoreSettings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(
                    PersistentCacheSettings.newBuilder()
                        .setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED)
                        .build()
                )
                .build()
        }.onFailure {
            Log.w(TAG, "cache settings ignored — Firestore was already in use: ${it.message}")
        }

        return db
    }
}
