package com.mw.churchattendance.data.auth

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import dagger.hilt.android.qualifiers.ApplicationContext
import com.mw.churchattendance.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

sealed class SignInResult {
    data class Success(val uid: String, val displayName: String) : SignInResult()
    data class Failure(val message: String) : SignInResult()
}

/**
 * Sign-in for the kids desk.
 *
 * Being authenticated is deliberately not enough to use the app. Every account must also have a
 * document under /staff, which only an admin can create, so somebody who signs themselves up
 * ends up with an account that can read nothing. The security rules enforce the same check
 * server-side — this class just fails fast and explains why.
 */
@Singleton
class AuthRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: FirebaseAuth?,
    private val firestore: FirebaseFirestore?
) {

    private companion object {
        const val TAG = "AUTH"
        const val PREFS = "auth_session"
        const val KEY_STAFF_NAME = "staff_name"
    }

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private val _staffName = MutableStateFlow(prefs.getString(KEY_STAFF_NAME, null))

    /** Who is running the desk right now, for the greeting. Null when signed out. */
    val staffName: StateFlow<String?> = _staffName.asStateFlow()

    /** True when Firebase is wired up at all. Without it the app runs fully local. */
    val isConfigured: Boolean get() = BuildConfig.HAS_FIREBASE

    val currentUid: String? get() = auth?.currentUser?.uid

    val isSignedIn: Boolean get() = currentUid != null

    suspend fun signIn(email: String, password: String): SignInResult {
        val auth = this.auth ?: return SignInResult.Failure("Firebase is not set up on this build")

        val uid = try {
            auth.signInWithEmailAndPassword(email.trim(), password).await()
                .user?.uid ?: return SignInResult.Failure("Sign in failed")
        } catch (e: FirebaseAuthInvalidUserException) {
            return SignInResult.Failure("No account for that email")
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            return SignInResult.Failure("Wrong email or password")
        } catch (e: Exception) {
            return SignInResult.Failure(e.message ?: "Could not reach Firebase")
        }

        // The roster lookup is a separate network call and can fail on its own. Letting that
        // exception escape used to take the whole app down on a bad connection.
        val staff = try {
            loadStaff(uid)
        } catch (e: FirebaseFirestoreException) {
            auth.signOut()
            // UNAVAILABLE covers both a genuinely dead network and a Firestore backend that
            // isn't there at all — a project with no database created reports the same code.
            // Saying "check your internet" for the second case sends people hunting the wrong
            // problem, so name both possibilities.
            return SignInResult.Failure(
                when (e.code) {
                    FirebaseFirestoreException.Code.UNAVAILABLE ->
                        "Cannot reach Firestore. Check the connection, and that the database " +
                            "has been created in the Firebase console."

                    FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Firestore rejected the read — publish the security rules for this project."

                    FirebaseFirestoreException.Code.NOT_FOUND ->
                        "No Firestore database for this project. Create one in the console."

                    else -> "Could not check the staff roster: ${e.code}"
                }
            )
        } catch (e: Exception) {
            auth.signOut()
            return SignInResult.Failure(e.message ?: "Could not check the staff roster")
        }

        return when (staff) {
            null -> {
                // Authenticated but not on the roster — don't leave them half signed in.
                auth.signOut()
                SignInResult.Failure("This account is not authorised for the kids desk")
            }

            else -> {
                cacheStaffName(staff)
                SignInResult.Success(uid, staff)
            }
        }
    }

    /**
     * Reloads the signed-in person's name, e.g. after the process was killed and restarted.
     * Falls back to whatever is cached rather than blanking the greeting on a flaky network.
     */
    suspend fun refreshStaffName() {
        val uid = currentUid
        if (uid == null) {
            _staffName.value = null
            return
        }
        if (_staffName.value != null) return
        try {
            loadStaff(uid)?.let { cacheStaffName(it) }
        } catch (e: Exception) {
            // The greeting is not worth a failure. Whatever was cached at sign-in stands.
            Log.w(TAG, "staff lookup failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Re-checks the roster on launch, so revoking someone takes effect next time they open it. */
    suspend fun verifyStillStaff(): Boolean {
        val uid = currentUid ?: return false
        return try {
            loadStaff(uid) != null
        } catch (e: Exception) {
            // Offline: trust the existing session rather than locking the desk out mid-service.
            true
        }
    }

    /**
     * Reads the roster entry. A plain get() gives up with "client is offline" the moment the
     * backend is unreachable, even when Firestore is holding a perfectly good cached copy, so
     * fall back to the cache explicitly rather than treating a weak signal as "not staff".
     */
    private suspend fun loadStaff(uid: String): String? {
        val ref = firestore?.collection("staff")?.document(uid) ?: return null

        val doc = try {
            ref.get(Source.SERVER).await()
        } catch (e: Exception) {
            Log.d(TAG, "roster: server read failed (${e.javaClass.simpleName}), trying cache")
            ref.get(Source.CACHE).await()
        }

        if (!doc.exists()) return null
        return doc.getString("name") ?: "Staff"
    }

    private fun cacheStaffName(name: String) {
        _staffName.value = name
        prefs.edit().putString(KEY_STAFF_NAME, name).apply()
    }

    fun signOut() {
        auth?.signOut()
        _staffName.value = null
        prefs.edit().remove(KEY_STAFF_NAME).apply()
    }
}
