package com.mw.churchattendance.util

import java.util.Calendar

/**
 * Ages, and the rooms they fall into.
 *
 * Deliberately knows nothing about [com.mw.churchattendance.data.model.Child] — the model calls
 * into here to derive its room, so anything pointing back the other way would be a cycle. It is
 * also pure and calendar-only, which is what lets the banding be unit tested without an emulator
 * or a device.
 */
object AgeBanding {

    /**
     * The rooms as the church runs them, youngest first.
     *
     * One source of truth for two things that must not drift: the banding below, and the
     * `classrooms` collection a device picks from. If a child could be banded into a room no
     * device is able to select, that child would be invisible to the helper collecting them.
     */
    val CLASSROOMS: List<String> = listOf(
        "crèche",
        "Little Angels",
        "Saints A",
        "Saints B",
        "Disciples",
        "Teen"
    )

    const val CRECHE = "crèche"
    const val TEEN = "Teen"

    /** Years completed, from a date of birth in epoch millis. Negative ages clamp to zero. */
    fun ageInYears(dobMillis: Long, now: Calendar = Calendar.getInstance()): Int {
        val dob = Calendar.getInstance().apply { timeInMillis = dobMillis }

        var age = now.get(Calendar.YEAR) - dob.get(Calendar.YEAR)
        // Birthday hasn't come round yet this year.
        if (now.get(Calendar.DAY_OF_YEAR) < dob.get(Calendar.DAY_OF_YEAR)) age -= 1

        return age.coerceAtLeast(0)
    }

    fun classForAge(age: Int): String = when (age) {
        in 0..2 -> "crèche"
        in 3..4 -> "Little Angels"
        in 5..6 -> "Saints A"
        in 7..8 -> "Saints B"
        in 9..12 -> "Disciples"
        else -> "Teen"
    }

    fun classForDob(dobMillis: Long, now: Calendar = Calendar.getInstance()): String =
        classForAge(ageInYears(dobMillis, now))

    fun ageLabel(dobMillis: Long, now: Calendar = Calendar.getInstance()): String =
        if (dobMillis <= 0L) "—" else "${ageInYears(dobMillis, now)} yrs"
}
