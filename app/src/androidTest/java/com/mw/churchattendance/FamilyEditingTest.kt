package com.mw.churchattendance

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.mw.churchattendance.data.auth.AuthRepository
import com.mw.churchattendance.data.model.CheckInSlot
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.remote.FirestoreSchema.Child as ChildFields
import com.mw.churchattendance.data.repository.TagRepository
import com.mw.churchattendance.util.AgeBanding
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * Editing a family, moving a child between rooms, and the two things the register has to keep
 * straight about how a child left the building.
 *
 * All of this was previously impossible or unrecorded: `registerFamily` was the only write path
 * into `parents` and `children`, so nothing on file could be corrected; a child's room never
 * moved with their age; and an end-of-session sweep closed attendance rows that looked
 * identical to a real collection.
 *
 *   firebase emulators:start --only firestore
 *   ./gradlew :app:connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class FamilyEditingTest {

    private lateinit var repo: TagRepository
    private lateinit var firestore: FirebaseFirestore

    companion object {
        private const val EMULATOR_HOST = "127.0.0.1"
        private const val EMULATOR_PORT = 8080

        @JvmStatic
        @BeforeClass
        fun pointAtEmulator() {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            FirebaseApp.initializeApp(context)
            FirebaseFirestore.getInstance().apply {
                useEmulator(EMULATOR_HOST, EMULATOR_PORT)
                firestoreSettings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                    .build()
            }
        }
    }

    @Before
    fun setUp() = runBlocking {
        firestore = FirebaseFirestore.getInstance()
        listOf("parents", "children", "tags", "tagAssignments", "attendance").forEach { name ->
            firestore.collection(name).get().await().documents
                .forEach { it.reference.delete().await() }
        }
        repo = TagRepository(
            firestore,
            AuthRepository(ApplicationProvider.getApplicationContext(), null, firestore)
        )
    }

    private suspend fun <T> settled(block: suspend () -> T): T =
        block().also { repo.awaitPendingWrites() }

    private fun dobForAge(years: Int): Long = Calendar.getInstance().apply {
        add(Calendar.YEAR, -years)
        add(Calendar.DAY_OF_YEAR, -10)
    }.timeInMillis

    private suspend fun family(
        parentName: String = "Jane Wanjiru",
        phone: String = "0700000001",
        children: List<Child>
    ): String = settled { repo.registerFamily(Parent(name = parentName, phone = phone), children) }

    // --------------------------------------------------------------------- editing

    @Test
    fun aParentRenameReachesTheDenormalisedCopyOnEveryChild() = runBlocking {
        val parentId = family(
            children = listOf(
                Child(name = "Amani", dob = dobForAge(6)),
                Child(name = "Baraka", dob = dobForAge(4))
            )
        )

        settled {
            repo.updateParent(
                parentId,
                name = "Jane Waweru",
                phone = "0711111111",
                authorisedCollectors = listOf("Grace Achieng"),
                collectionNotes = "Grandmother collects on the third Sunday"
            )
        }

        // The fan-out is the whole reason a rename is a batch: family lookup reads the parent's
        // name off the child document, so a half-applied rename shows two different families.
        val kids = repo.getChildrenOfParent(parentId)
        assertEquals(2, kids.size)
        kids.forEach {
            assertEquals("Jane Waweru", it.parentName)
            assertEquals("0711111111", it.parentPhone)
        }

        val parent = repo.getParent(parentId)
        assertEquals(listOf("Grace Achieng"), parent?.authorisedCollectors)
        assertTrue(parent?.collectionNotes?.contains("Grandmother") == true)
    }

    @Test
    fun editingAChildRecordsWhetherTheRoomWasDeliberate() = runBlocking {
        val parentId = family(children = listOf(Child(name = "Neema", dob = dobForAge(6))))
        val child = repo.getChildrenOfParent(parentId).first()
        assertEquals("Saints A", child.room)

        // Pinned somewhere other than their age band: that is an override, and it has to be
        // stored as one rather than as a room name nothing can tell apart from a stale cache.
        settled {
            repo.updateChild(
                child.childId,
                name = "Neema Wanjiru",
                dob = child.dob,
                classOverride = "Saints B",
                allergies = "Peanuts",
                notes = ""
            )
        }

        val pinned = repo.getChild(child.childId)!!
        assertEquals("Neema Wanjiru", pinned.name)
        assertEquals("Saints B", pinned.room)
        assertEquals("Saints B", pinned.classOverride)
        assertEquals(ChildFields.SOURCE_MANUAL, pinned.classSource)
        assertEquals("Peanuts", pinned.allergies)
        assertFalse("a deliberate placement is not a pending move", pinned.needsPromotion)

        // Clearing the override hands the child back to their age band.
        settled {
            repo.updateChild(pinned.childId, pinned.name, pinned.dob, classOverride = null)
        }
        val released = repo.getChild(child.childId)!!
        assertNull(released.classOverride)
        assertEquals(ChildFields.SOURCE_AUTO, released.classSource)
        assertEquals("Saints A", released.room)
    }

    @Test
    fun aChildInsideTheBuildingCannotBeDeletedOutOfTheRoster() = runBlocking {
        val parentId = family(children = listOf(Child(name = "Zawadi", dob = dobForAge(5))))
        val child = repo.getChildrenOfParent(parentId).first()

        settled {
            repo.checkInFamily(
                parentId, "04FOB01",
                listOf(CheckInSlot(child = child, present = true, wristbandId = "04BAND1"))
            )
        }

        // Deleting them here would strand their wristband marked as out with nobody to return it.
        val refused = settled { repo.deleteChild(child.childId) }
        assertTrue(refused is CheckOutResult.Failure)
        assertNotNull(repo.getChild(child.childId))

        val refusedFamily = settled { repo.deleteFamily(parentId) }
        assertTrue(refusedFamily is CheckOutResult.Failure)

        // Collect them and it is allowed.
        settled { repo.checkOutChildren(parentId, listOf(child.childId), "Jane Wanjiru") }
        assertTrue(settled { repo.deleteChild(child.childId) } is CheckOutResult.Success)
        assertNull(repo.getChild(child.childId))
    }

    @Test
    fun deletingAFamilyLeavesTheirAttendanceHistoryBehind() = runBlocking {
        val parentId = family(children = listOf(Child(name = "Imani", dob = dobForAge(8))))
        val child = repo.getChildrenOfParent(parentId).first()

        settled {
            repo.checkInFamily(
                parentId, "04FOB02",
                listOf(CheckInSlot(child = child, present = true, wristbandId = "04BAND2"))
            )
        }
        settled { repo.checkOutChildren(parentId, listOf(child.childId), "Jane Wanjiru") }
        settled { repo.deleteFamily(parentId) }

        assertNull(repo.getParent(parentId))
        assertTrue(repo.getChildrenOfParent(parentId).isEmpty())

        // A safeguarding record outlives the roster entry it points at.
        val history = firestore.collection("attendance").get().await()
        assertEquals(1, history.size())
    }

    // ------------------------------------------------------------------ promotions

    @Test
    fun aChildWhoHasAgedOutIsListedForPromotionButNeverHiddenMeanwhile() = runBlocking {
        val parentId = family(children = listOf(Child(name = "Tumaini", dob = dobForAge(6))))
        val child = repo.getChildrenOfParent(parentId).first()

        // Rewind their birth date by two years, as a birthday would.
        settled {
            repo.updateChild(child.childId, child.name, dobForAge(8), classOverride = null)
        }
        // Then put the stored room back to where it was, which is the state a real birthday
        // leaves behind: the cache says Saints A, the child is eight.
        firestore.collection("children").document(child.childId)
            .update(ChildFields.CHILD_CLASS, "Saints A").await()

        val stale = repo.getChild(child.childId)!!
        assertEquals("the derived room must already be correct", "Saints B", stale.room)
        assertTrue(stale.needsPromotion)

        assertEquals(1, settled { repo.applyPromotions() })

        val moved = repo.getChild(child.childId)!!
        assertEquals("Saints B", moved.childClass)
        assertFalse(moved.needsPromotion)
        assertEquals("promotion is idempotent", 0, settled { repo.applyPromotions() })
    }

    @Test
    fun reconcileTreatsALegacyRoomThatDisagreesWithTheAgeAsDeliberate() = runBlocking {
        val parentId = family(children = listOf(Child(name = "Upendo", dob = dobForAge(6))))
        val child = repo.getChildrenOfParent(parentId).first()

        // Forge a pre-classSource document: a room somebody typed, and no provenance recorded.
        firestore.collection("children").document(child.childId).update(
            mapOf(
                ChildFields.CHILD_CLASS to "Disciples",
                ChildFields.CLASS_OVERRIDE to null,
                ChildFields.CLASS_SOURCE to ""
            )
        ).await()

        assertEquals(1, settled { repo.reconcileClassrooms() })

        val preserved = repo.getChild(child.childId)!!
        assertEquals("Disciples", preserved.classOverride)
        assertEquals(ChildFields.SOURCE_MANUAL, preserved.classSource)
        assertEquals("Disciples", preserved.room)

        // Safe to run on every launch: nothing is left with a blank provenance to re-migrate.
        assertEquals(0, settled { repo.reconcileClassrooms() })
    }

    @Test
    fun reconcileLeavesALegacyRoomThatMatchesTheAgeFollowingTheBanding() = runBlocking {
        val parentId = family(children = listOf(Child(name = "Furaha", dob = dobForAge(6))))
        val child = repo.getChildrenOfParent(parentId).first()

        firestore.collection("children").document(child.childId).update(
            mapOf(
                ChildFields.CHILD_CLASS to AgeBanding.classForDob(child.dob),
                ChildFields.CLASS_OVERRIDE to null,
                ChildFields.CLASS_SOURCE to ""
            )
        ).await()

        settled { repo.reconcileClassrooms() }

        val followed = repo.getChild(child.childId)!!
        assertNull("no override should be invented", followed.classOverride)
        assertEquals(ChildFields.SOURCE_AUTO, followed.classSource)
    }

    // ----------------------------------------------------------------- safeguarding

    @Test
    fun aCollectionRecordsWhoTookTheChildAndASweepRecordsThatNobodyDid() = runBlocking {
        val parentId = family(
            children = listOf(
                Child(name = "Salama", dob = dobForAge(5)),
                Child(name = "Rehema", dob = dobForAge(7))
            )
        )
        val kids = repo.getChildrenOfParent(parentId).sortedBy { it.name }

        settled {
            repo.checkInFamily(
                parentId, "04FOB03",
                kids.mapIndexed { i, c -> CheckInSlot(c, present = true, wristbandId = "04BND$i") }
            )
        }

        // One is collected by a named person.
        settled { repo.checkOutChildren(parentId, listOf(kids[0].childId), "Grace Achieng") }

        // The other is still inside when the session is swept.
        settled { repo.releaseAllTags() }

        val rows = firestore.collection("attendance").get().await().documents
            .map { it.data!! }
            .associateBy { it["childName"] as String }

        val collected = rows["Rehema"]!!
        assertEquals("Grace Achieng", collected["collectedByName"])
        assertEquals(false, collected["closedInBulk"])

        // The sweep must stay distinguishable from a handover: nobody came for this child.
        val swept = rows["Salama"]!!
        assertNull(swept["collectedByName"])
        assertEquals(true, swept["closedInBulk"])
    }

    @Test
    fun theRegisterSnapshotsTheRoomTheChildIsActuallyIn() = runBlocking {
        val parentId = family(children = listOf(Child(name = "Bahati", dob = dobForAge(8))))
        val child = repo.getChildrenOfParent(parentId).first()

        // A stale cached room must not end up on the attendance record.
        firestore.collection("children").document(child.childId)
            .update(ChildFields.CHILD_CLASS, "crèche").await()

        val stale = repo.getChild(child.childId)!!
        settled {
            repo.checkInFamily(
                parentId, "04FOB04",
                listOf(CheckInSlot(stale, present = true, wristbandId = "04BAND9"))
            )
        }

        val row = firestore.collection("attendance").get().await().documents.first()
        assertEquals("Saints B", row.getString("className"))
    }
}
