package com.mw.churchattendance.data.report

import com.mw.churchattendance.data.model.Attendance
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What a register adds up to over a range of Sundays.
 *
 * Pure, and deliberately so: everything here is arithmetic over a list, which means it is unit
 * testable without an emulator, a device or a Firestore connection — none of which the existing
 * test suite could do.
 */
data class AttendanceReport(
    val checkIns: Int = 0,
    val distinctChildren: Int = 0,
    val sessions: Int = 0,
    val byRoom: List<RoomTally> = emptyList(),
    /** Rows the end-of-session sweep closed: nobody came for these children. */
    val neverCollected: Int = 0,
    /** Rows still open — the child is inside right now. Not a failure, just not finished. */
    val stillInside: Int = 0
) {
    data class RoomTally(val room: String, val checkIns: Int, val children: Int)

    companion object {
        fun of(rows: List<Attendance>): AttendanceReport {
            if (rows.isEmpty()) return AttendanceReport()

            return AttendanceReport(
                checkIns = rows.size,
                distinctChildren = rows.distinctBy { it.childId }.size,
                sessions = rows.distinctBy { it.sessionDate }.size,
                byRoom = rows.groupBy { it.className.ifBlank { "—" } }
                    .map { (room, forRoom) ->
                        RoomTally(room, forRoom.size, forRoom.distinctBy { it.childId }.size)
                    }
                    .sortedByDescending { it.checkIns },
                // Two different things, and folding them together reads as an accusation. A
                // row closed by the sweep means nobody came for that child — worth flagging. A
                // row with no checkout time on today's register just means they are still in
                // the building, which is the normal state for most of a service.
                neverCollected = rows.count { it.closedInBulk },
                stillInside = rows.count { !it.closedInBulk && it.checkOutTime == null }
            )
        }
    }
}

/**
 * The register as a spreadsheet.
 *
 * RFC 4180 quoting throughout rather than only where it looks necessary: names in this data set
 * contain apostrophes and the occasional comma, and a single unquoted one silently shifts every
 * column after it — a corruption nobody notices until the totals are already wrong.
 */
object AttendanceCsv {

    val HEADERS = listOf(
        "Session date", "Room", "Child", "Parent", "Checked in", "Checked out",
        "Collected by", "Closed in bulk", "Wristband", "Fob"
    )

    fun build(rows: List<Attendance>): String = buildString {
        appendLine(HEADERS.joinToString(",") { quote(it) })
        rows.forEach { row ->
            appendLine(
                listOf(
                    row.sessionDate,
                    row.className,
                    row.childName,
                    row.parentName,
                    time(row.checkInTime),
                    row.checkOutTime?.let(::time).orEmpty(),
                    row.collectedByName.orEmpty(),
                    if (row.closedInBulk) "yes" else "",
                    row.wristbandId.orEmpty(),
                    row.fobId.orEmpty()
                ).joinToString(",") { quote(it) }
            )
        }
    }

    fun fileName(from: String, to: String): String = "attendance_${from}_to_$to.csv"

    private fun quote(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

    private fun time(millis: Long): String =
        if (millis <= 0L) "" else TIME_FORMAT.format(Date(millis))

    private val TIME_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
}
