package com.mw.churchattendance

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.mw.churchattendance.data.auth.AuthRepository
import com.mw.churchattendance.data.model.CheckInResult
import com.mw.churchattendance.data.model.CheckInSlot
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.repository.TagRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The rule under test: wristbands and fobs belong to the church, not to a family. They are
 * loaned for a session, returned, and immediately reusable by anyone else.
 *
 * Runs against the Firestore emulator, so it exercises the real backend semantics — batched
 * writes, document reads, query behaviour — rather than an in-memory stand-in.
 *
 * The repository commits without waiting for the backend, so that a room with no signal is not
 * held up by one (see TagRepository.commitLocally). Every mutation here therefore goes through
 * [settled], which drains the write queue before the assertions look for server-side truth.
 *
 *   firebase emulators:start --only firestore
 *   ./gradlew :app:connectedDebugAndroidTest
 *
 * 10.0.2.2 is the host as seen from an emulator. On a physical device set EMULATOR_HOST to the
 * machine's LAN address.
 */
@RunWith(AndroidJUnit4::class)
class TagPoolTest {

    private lateinit var repo: TagRepository

    private val fob = "04A1B2C3D4E5F6"
    private val band = "04FFEEDDCCBBAA"

    companion object {
        private const val EMULATOR_HOST = "127.0.0.1"
        private const val EMULATOR_PORT = 8080

        @JvmStatic
        @BeforeClass
        fun pointAtEmulator() {
            val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            FirebaseApp.initializeApp(context)
            FirebaseFirestore.getInstance().apply {
                useEmulator(EMULATOR_HOST, EMULATOR_PORT)
                // Memory-only, so no test can inherit a cache another one left behind. The app
                // itself does the opposite — see FirebaseModule, which pins an unlimited
                // persistent cache precisely so a room with no signal keeps working.
                firestoreSettings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                    .build()
            }
        }
    }

    @Before
    fun setUp() = runBlocking {
        val firestore = FirebaseFirestore.getInstance()
        // Each test starts from an empty congregation.
        listOf("parents", "children", "tags", "tagAssignments", "attendance").forEach { name ->
            firestore.collection(name).get().await().documents.forEach { it.reference.delete().await() }
        }
        repo = TagRepository(firestore, AuthRepository(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(), null, firestore
        ))
    }

    /**
     * Runs a mutation and waits for the backend to acknowledge it.
     *
     * Production deliberately does not do this: a check-in is durable the moment it is written
     * locally, and blocking on the server would strand a classroom with no signal. Tests are the
     * exception — they assert on what the emulator holds, so they have to let the queue drain.
     */
    private suspend fun <T> settled(block: suspend () -> T): T =
        block().also { repo.awaitPendingWrites() }

    private suspend fun family(name: String, phone: String, childName: String): Pair<String, Child> {
        val parentId = settled {
            repo.registerFamily(
                Parent(name = name, phone = phone),
                listOf(Child(name = childName, dob = 0L, classOverride = "Saints A"))
            )
        }
        return parentId to repo.getChildrenOfParent(parentId).first()
    }

    @Test
    fun tagIsLoanedThenReturnedThenReusedByAnotherFamily() = runBlocking {
        val (parentA, childA) = family("Jane", "0700000001", "Amani")
        val (parentB, childB) = family("Peter", "0700000002", "Baraka")

        // --- Family A takes the tags off the shelf ---------------------------------------
        val checkIn = settled {
            repo.checkInFamily(
                parentA, fob, listOf(CheckInSlot(child = childA, present = true, wristbandId = band))
            )
        }
        assertTrue("check-in failed: $checkIn", checkIn is CheckInResult.Success)

        val asFob = repo.resolveTag(fob)
        assertTrue(asFob is TagResolution.Fob)
        assertEquals(parentA, (asFob as TagResolution.Fob).parent.parentId)

        val asBand = repo.resolveTag(band)
        assertTrue(asBand is TagResolution.Wristband)
        assertEquals(childA.childId, (asBand as TagResolution.Wristband).child.childId)

        // --- While out, nobody else can be given them ------------------------------------
        val stolen = settled {
            repo.checkInFamily(
                parentB, fob, listOf(CheckInSlot(child = childB, present = true, wristbandId = band))
            )
        }
        assertTrue("a tag still out was reassigned: $stolen", stolen is CheckInResult.Failure)

        // --- Family A collects: both tags go back to the shelf ----------------------------
        val checkOut = settled { repo.checkOutChildren(parentA, listOf(childA.childId)) }
        assertTrue(checkOut is CheckOutResult.Success)
        val returned = (checkOut as CheckOutResult.Success).tagsReturned
        assertTrue("wristband not returned: $returned", returned.contains(band))
        assertTrue("fob not returned: $returned", returned.contains(fob))
        assertTrue(checkOut.fobReturned)

        assertTrue(repo.resolveTag(fob) is TagResolution.Available)
        assertTrue(repo.resolveTag(band) is TagResolution.Available)
        assertNull(repo.getActiveWristbandFor(childA.childId))
        assertNull(repo.getActiveFobFor(parentA))

        // --- The very same hardware now belongs to a different family ---------------------
        val reuse = settled {
            repo.checkInFamily(
                parentB, fob, listOf(CheckInSlot(child = childB, present = true, wristbandId = band))
            )
        }
        assertTrue("reassignment failed: $reuse", reuse is CheckInResult.Success)
        assertEquals(parentB, (repo.resolveTag(fob) as TagResolution.Fob).parent.parentId)
        assertEquals(
            childB.childId,
            (repo.resolveTag(band) as TagResolution.Wristband).child.childId
        )
    }

    @Test
    fun oneFobCoversEveryChildAndComesBackWithTheLastOne() = runBlocking {
        val parentId = settled {
            repo.registerFamily(
                Parent(name = "Ruth", phone = "0700000006"),
                listOf(
                    Child(name = "Kioko", dob = 0L, classOverride = "Saints A"),
                    Child(name = "Mueni", dob = 0L, classOverride = "Disciples")
                )
            )
        }
        val kids = repo.getChildrenOfParent(parentId)
        assertEquals(2, kids.size)

        val result = settled {
            repo.checkInFamily(
                parentId, fob, kids.mapIndexed { i, c -> CheckInSlot(c, true, "04BAND$i") }
            )
        }
        assertTrue(result is CheckInResult.Success)

        // Collecting the first child keeps the fob out — the second is still inside.
        val first = settled { repo.checkOutChildren(parentId, listOf(kids[0].childId)) }
        assertEquals(1, (first as CheckOutResult.Success).remainingInside)
        assertTrue(repo.resolveTag(fob) is TagResolution.Fob)
        assertTrue(repo.resolveTag("04BAND0") is TagResolution.Available)

        // Collecting the last one hands the fob back.
        val second = settled { repo.checkOutChildren(parentId, listOf(kids[1].childId)) }
        assertTrue((second as CheckOutResult.Success).fobReturned)
        assertTrue(repo.resolveTag(fob) is TagResolution.Available)
    }

    @Test
    fun theSameWristbandCannotGoOnTwoChildrenAtOnce() = runBlocking {
        val parentId = settled {
            repo.registerFamily(
                Parent(name = "Esther", phone = "0700000007"),
                listOf(
                    Child(name = "Tumaini", dob = 0L, classOverride = "Saints A"),
                    Child(name = "Upendo", dob = 0L, classOverride = "Saints B")
                )
            )
        }
        val kids = repo.getChildrenOfParent(parentId)
        val result = settled {
            repo.checkInFamily(parentId, fob, kids.map { CheckInSlot(it, true, band) })
        }
        assertTrue(result is CheckInResult.Failure)
    }

    @Test
    fun aFobCannotBeReturnedWhileChildrenAreStillInClass() = runBlocking {
        val (parentId, child) = family("Mary", "0700000003", "Neema")
        settled { repo.checkInFamily(parentId, fob, listOf(CheckInSlot(child, true, band))) }

        // The fob is the claim ticket — handing it back early would strand the child.
        assertTrue(settled { repo.returnTag(fob) } is CheckOutResult.Failure)

        // Returning the wristband checks that child out, which frees the fob too.
        assertTrue(settled { repo.returnTag(band) } is CheckOutResult.Success)
        assertTrue(repo.resolveTag(fob) is TagResolution.Available)
    }

    @Test
    fun endOfDaySweepReturnsEverythingStillOut() = runBlocking {
        val (parentA, childA) = family("Grace", "0700000004", "Zawadi")
        val (parentB, childB) = family("Sam", "0700000005", "Imani")

        settled { repo.checkInFamily(parentA, fob, listOf(CheckInSlot(childA, true, band))) }
        settled { repo.checkInFamily(parentB, "04AAAA", listOf(CheckInSlot(childB, true, "04BBBB"))) }

        assertEquals(4, settled { repo.releaseAllTags() })
        listOf(fob, band, "04AAAA", "04BBBB").forEach {
            assertTrue("$it still out", repo.resolveTag(it) is TagResolution.Available)
        }
    }
}
