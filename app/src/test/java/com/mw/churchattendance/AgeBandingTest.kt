package com.mw.churchattendance

import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.util.AgeBanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * The banding, and the rule that a child's room follows their age.
 *
 * This is the logic behind the bug that made a child invisible: their room was stamped once at
 * registration and never recomputed, so a birthday moved them in real life and nowhere else.
 * It is pure arithmetic over a calendar, which is why it can be tested here rather than on a
 * device against an emulator — until now the project had no test that could run at all without
 * both.
 */
class AgeBandingTest {

    private fun dobForAge(years: Int, daysEarlier: Int = 5): Long =
        Calendar.getInstance().apply {
            add(Calendar.YEAR, -years)
            add(Calendar.DAY_OF_YEAR, -daysEarlier)
        }.timeInMillis

    @Test
    fun `every band covers the ages it claims`() {
        val expected = mapOf(
            0 to "crèche", 1 to "crèche", 2 to "crèche",
            3 to "Little Angels", 4 to "Little Angels",
            5 to "Saints A", 6 to "Saints A",
            7 to "Saints B", 8 to "Saints B",
            9 to "Disciples", 10 to "Disciples", 11 to "Disciples", 12 to "Disciples",
            13 to "Teen", 15 to "Teen", 17 to "Teen"
        )
        expected.forEach { (age, room) ->
            assertEquals("age $age", room, AgeBanding.classForAge(age))
        }
    }

    @Test
    fun `every band names a room a device can actually select`() {
        // A child banded into a room absent from the picker would be invisible to the helper
        // collecting them, which is the failure this pairing exists to prevent.
        (0..18).forEach { age ->
            assertTrue(
                "age $age lands in a room no handset lists",
                AgeBanding.CLASSROOMS.contains(AgeBanding.classForAge(age))
            )
        }
    }

    @Test
    fun `a birthday that has not happened yet this year does not count`() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 1) }
        val bornLaterInTheYear = Calendar.getInstance().apply {
            set(2020, Calendar.DECEMBER, 1)
        }.timeInMillis

        // Born Dec 2020, asked in Mar 2026: five calendar years, but only five birthdays once
        // December comes round. Counting the year difference alone would say six.
        assertEquals(5, AgeBanding.ageInYears(bornLaterInTheYear, now))
    }

    @Test
    fun `a future date of birth clamps to zero rather than going negative`() {
        val notYetBorn = Calendar.getInstance().apply { add(Calendar.YEAR, 2) }.timeInMillis
        assertEquals(0, AgeBanding.ageInYears(notYetBorn))
        assertEquals(AgeBanding.CRECHE, AgeBanding.classForDob(notYetBorn))
    }

    @Test
    fun `a child with no override follows their age, not their stored room`() {
        // The exact shape of the bug: stored room says Saints A, the child is now seven.
        val child = Child(name = "Neema", dob = dobForAge(7), childClass = "Saints A")

        assertEquals("Saints B", child.room)
        assertTrue("a stale stored room should show up as a pending promotion", child.needsPromotion)
    }

    @Test
    fun `an override outranks the age band and survives a birthday`() {
        val keptBack = Child(
            name = "Baraka",
            dob = dobForAge(7),
            childClass = "Saints A",
            classOverride = "Saints A"
        )

        assertEquals("Saints A", keptBack.room)
        assertFalse("a deliberate placement is not a pending promotion", keptBack.needsPromotion)
    }

    @Test
    fun `a blank override is treated as absent`() {
        // Firestore will happily store "" where the intent was null, and an empty string must
        // not be allowed to pin a child to a room with no name.
        val child = Child(name = "Imani", dob = dobForAge(4), classOverride = "")
        assertEquals("Little Angels", child.room)
    }

    @Test
    fun `safeguarding notes are flagged from either field`() {
        assertFalse(Child(name = "A").hasSafeguardingNote)
        assertTrue(Child(name = "B", allergies = "Peanuts").hasSafeguardingNote)
        assertTrue(Child(name = "C", notes = "Collected by grandmother").hasSafeguardingNote)
    }
}
