package com.mw.churchattendance.data.seed

import android.util.Log
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.repository.TagRepository
import com.mw.churchattendance.util.AgeBanding
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Fills an empty database with a realistic congregation so the desk flow can be exercised
 * without registering 50 families by hand.
 *
 * Only ever seeds people. Tags are deliberately left out — a wristband or fob means nothing
 * until it is scanned off the shelf at check-in, so pre-seeding assignments would contradict
 * the thing we want to test.
 *
 * **Never runs on its own.** It used to fire from `HomeViewModel.init` behind a
 * `familyCount() == 0` guard, which sounds safe and is not: the count is taken against the
 * *shared* backend, so the first person to sign in on a real church project that had not yet
 * registered anybody got fifty invented families written into it — and, at the time, no way
 * whatsoever to remove them. Seeding is now an explicit act with an explicit undo, and both are
 * debug-only. See [wipe].
 */
@Singleton
class DemoDataSeeder @Inject constructor(
    private val repository: TagRepository
) {

    /**
     * Writes the demo congregation. Refuses if anybody is already registered, because seeding
     * on top of a real roster mixes invented children into it, and the two are only
     * distinguishable afterwards by a flag the real ones do not carry.
     */
    suspend fun seed(): SeedResult {
        if (repository.familyCount() > 0) {
            return SeedResult.Refused(
                "There are already families on file. Demo data is only for an empty database."
            )
        }
        return SeedResult.Seeded(write())
    }

    /** Takes back exactly what [seed] wrote, matched on the flag it stamps. */
    suspend fun wipe(): SeedResult = SeedResult.Wiped(repository.wipeDemoData())

    private suspend fun write(): Int {
        // Fixed seed so every install gets the same congregation — makes bugs reproducible.
        val random = Random(20260824)
        val now = Calendar.getInstance()

        var childTotal = 0
        PARENTS.forEachIndexed { index, parentName ->
            val phone = "07%02d%06d".format(10 + (index % 80), 100000 + index * 4231 % 899999)

            // Most families bring one or two; a few bring three or four.
            val childCount = when {
                index % 11 == 0 -> 4
                index % 5 == 0 -> 3
                index % 2 == 0 -> 2
                else -> 1
            }

            val surname = parentName.substringAfterLast(' ')
            val children = (0 until childCount).map { childIndex ->
                // Spread ages 0..15 so every class fills up: crèche through Teen.
                val ageYears = AGE_SPREAD[(index * 5 + childIndex * 7) % AGE_SPREAD.size]
                val dob = (now.clone() as Calendar).apply {
                    add(Calendar.YEAR, -ageYears)
                    add(Calendar.DAY_OF_YEAR, -random.nextInt(0, 330))
                }.timeInMillis

                Child(
                    name = "${CHILD_NAMES[(index * 11 + childIndex * 17) % CHILD_NAMES.size]} $surname",
                    dob = dob,
                    // No childClass and no override: the room follows the date of birth, which
                    // is what a real registration does now. Stamping one here would have seeded
                    // exactly the staleness the derived room exists to prevent.
                    parentId = "",
                    demo = true
                )
            }

            repository.registerFamily(
                Parent(name = parentName, phone = phone, demo = true),
                children
            )
            childTotal += children.size
        }

        Log.d("SEED", "Seeded ${PARENTS.size} families / $childTotal children")
        return childTotal
    }

    private companion object {
        /**
         * Three ages per class so all six classes fill up evenly. The bands come from
         * [AgeBanding.classForDob]: crèche 0-2, Little Angels 3-4, Saints A 5-6,
         * Saints B 7-8, Disciples 9-12, Teen 13+.
         */
        val AGE_SPREAD = listOf(
            1, 4, 6, 8, 11, 14,
            0, 3, 5, 7, 9, 13,
            2, 4, 5, 8, 12, 15
        )

        val PARENTS = listOf(
            "Jane Wanjiru", "Peter Otieno", "Grace Achieng", "Samuel Kimani", "Mary Njeri",
            "David Mwangi", "Esther Wambui", "Joseph Kariuki", "Ruth Adhiambo", "Daniel Mutua",
            "Faith Nyambura", "Stephen Ochieng", "Alice Muthoni", "Patrick Njoroge", "Lucy Wairimu",
            "George Omondi", "Sarah Chebet", "Anthony Kiptoo", "Rebecca Atieno", "Martin Waweru",
            "Beatrice Wangui", "Charles Barasa", "Dorcas Kerubo", "Elijah Maina", "Florence Nekesa",
            "Kevin Onyango", "Hannah Wanjiku", "Isaac Kipchoge", "Joyce Moraa", "Lawrence Mbugua",
            "Miriam Akinyi", "Nicholas Gitau", "Olivia Chepkoech", "Paul Kamau", "Priscilla Auma",
            "Robert Wekesa", "Sylvia Nduta", "Timothy Rotich", "Veronica Kavata", "Wilson Mutiso",
            "Agnes Wangeci", "Brian Mokaya", "Caroline Jelagat", "Dennis Kilonzo", "Emily Wanjala",
            "Francis Ndung'u", "Gladys Simiyu", "Henry Kibet", "Irene Syombua", "James Muriithi"
        )

        val CHILD_NAMES = listOf(
            "Amani", "Baraka", "Neema", "Zawadi", "Imani", "Tumaini", "Upendo", "Furaha",
            "Salama", "Rehema", "Bahati", "Subira", "Mwangi", "Wanjiku", "Kioko", "Mueni",
            "Sifa", "Nuru", "Pendo", "Malaika", "Jabali", "Zuri", "Anaya", "Elias",
            "Mercy", "Brian", "Cynthia", "Derrick", "Eunice", "Felix", "Gloria", "Hosea",
            "Ivy", "Jayden", "Kelvin", "Lulu", "Maureen", "Nathan", "Onyi", "Purity",
            "Quinter", "Ryan", "Shirleen", "Tevin", "Ushindi", "Vincent", "Wema", "Yusuf",
            "Zipporah", "Abel", "Bree", "Collins"
        )
    }
}

sealed class SeedResult {
    data class Seeded(val children: Int) : SeedResult()
    data class Wiped(val documents: Int) : SeedResult()
    data class Refused(val message: String) : SeedResult()
}
