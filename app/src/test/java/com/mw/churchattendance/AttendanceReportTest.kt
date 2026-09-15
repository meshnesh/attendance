package com.mw.churchattendance

import com.mw.churchattendance.data.model.Attendance
import com.mw.churchattendance.data.report.AttendanceCsv
import com.mw.churchattendance.data.report.AttendanceReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttendanceReportTest {

    private fun row(
        child: String,
        room: String = "Saints A",
        date: String = "2026-09-13",
        checkOut: Long? = 1_000L,
        bulk: Boolean = false,
        collectedBy: String? = "Jane Wanjiru"
    ) = Attendance(
        childId = child,
        childName = child,
        className = room,
        parentId = "p-$child",
        parentName = "Parent of $child",
        sessionDate = date,
        checkInTime = 500L,
        checkOutTime = checkOut,
        closedInBulk = bulk,
        collectedByName = collectedBy
    )

    @Test
    fun `an empty range reports nothing rather than dividing by zero`() {
        val report = AttendanceReport.of(emptyList())
        assertEquals(0, report.checkIns)
        assertEquals(0, report.sessions)
        assertTrue(report.byRoom.isEmpty())
    }

    @Test
    fun `children are counted once however many times they attend`() {
        val report = AttendanceReport.of(
            listOf(
                row("Amani", date = "2026-09-06"),
                row("Amani", date = "2026-09-13"),
                row("Baraka", date = "2026-09-13")
            )
        )

        assertEquals("check-ins count every visit", 3, report.checkIns)
        assertEquals("children count each person once", 2, report.distinctChildren)
        assertEquals("sessions count each date once", 2, report.sessions)
    }

    @Test
    fun `rooms are tallied separately and ordered by size`() {
        val report = AttendanceReport.of(
            listOf(
                row("Amani", room = "Disciples"),
                row("Baraka", room = "Saints A"),
                row("Neema", room = "Saints A")
            )
        )

        assertEquals(listOf("Saints A", "Disciples"), report.byRoom.map { it.room })
        assertEquals(2, report.byRoom.first().checkIns)
        assertEquals(2, report.byRoom.first().children)
    }

    @Test
    fun `a bulk-closed record is never counted as a collection`() {
        // The distinction the whole closedInBulk flag exists for: nobody came for these
        // children, the desk simply cleared the board at the end of the session.
        val report = AttendanceReport.of(
            listOf(
                row("Amani"),
                row("Baraka", checkOut = 2_000L, bulk = true, collectedBy = null),
                row("Neema", checkOut = null, collectedBy = null)
            )
        )

        assertEquals("only the swept row", 1, report.neverCollected)
    }

    @Test
    fun `a child still in the building is not reported as uncollected`() {
        // Every row on a live register has no checkout time yet. Counting those as "not
        // collected" made today's report accuse the desk of losing three children who were
        // sitting in their rooms.
        val report = AttendanceReport.of(
            listOf(
                row("Amani", checkOut = null, collectedBy = null),
                row("Baraka", checkOut = null, collectedBy = null),
                row("Neema", checkOut = 2_000L, bulk = true, collectedBy = null)
            )
        )

        assertEquals(2, report.stillInside)
        assertEquals(1, report.neverCollected)
    }

    @Test
    fun `a blank room still gets a tally rather than disappearing`() {
        val report = AttendanceReport.of(listOf(row("Amani", room = "")))
        assertEquals(listOf("—"), report.byRoom.map { it.room })
    }
}

class AttendanceCsvTest {

    private val row = Attendance(
        childId = "c1",
        childName = "Amani Ndung'u",
        className = "Saints A",
        parentId = "p1",
        parentName = "Francis Ndung'u",
        sessionDate = "2026-09-13",
        checkInTime = 0L,
        checkOutTime = null,
        collectedByName = null
    )

    @Test
    fun `the header row names every column`() {
        val csv = AttendanceCsv.build(emptyList())
        assertEquals(1, csv.trim().lines().size)
        AttendanceCsv.HEADERS.forEach { assertTrue(csv.contains(it)) }
    }

    @Test
    fun `a comma in a name does not shift every column after it`() {
        // The corruption nobody notices until the totals are already wrong.
        val csv = AttendanceCsv.build(listOf(row.copy(childName = "Otieno, Peter")))
        assertTrue(csv.contains("\"Otieno, Peter\""))
        assertEquals(2, csv.trim().lines().size)
    }

    @Test
    fun `a quote in a name is doubled, per RFC 4180`() {
        val csv = AttendanceCsv.build(listOf(row.copy(childName = "The \"Twins\"")))
        assertTrue(csv.contains("\"The \"\"Twins\"\"\""))
    }

    @Test
    fun `an uncollected child leaves the checkout column empty rather than showing an epoch`() {
        val csv = AttendanceCsv.build(listOf(row))
        val fields = csv.trim().lines()[1]
        // checkInTime is 0L, which must not render as 1970.
        assertTrue("epoch leaked into the export: $fields", !fields.contains("1970"))
    }

    @Test
    fun `the file name carries the range it covers`() {
        assertEquals(
            "attendance_2026-08-01_to_2026-08-31.csv",
            AttendanceCsv.fileName("2026-08-01", "2026-08-31")
        )
    }
}
