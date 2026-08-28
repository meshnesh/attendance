package com.mw.churchattendance.util

import com.mw.churchattendance.data.model.Child
import java.util.Calendar
import java.util.Date

object UtilsMethods {

    /**
     * The rooms as the church runs them, youngest first.
     *
     * One source of truth for two things that must not drift: the age banding below, and the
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

    private fun classForAge(age: Int): String = when (age) {
        in 0..2 -> "crèche"
        in 3..4 -> "Little Angels"
        in 5..6 -> "Saints A"
        in 7..8 -> "Saints B"
        in 9..12 -> "Disciples"
        else -> "Teen"
    }

    fun getClassNameFromDob(dobMillis: Long): String {
        val today = Calendar.getInstance()
        val dob = Calendar.getInstance().apply { timeInMillis = dobMillis }

        var age = today.get(Calendar.YEAR) - dob.get(Calendar.YEAR)
        // Birthday hasn't occurred yet this year.
        if (today.get(Calendar.DAY_OF_YEAR) < dob.get(Calendar.DAY_OF_YEAR)) age -= 1

        return classForAge(age)
    }

    fun Child.getAgeFromDob(): String {
        return try {
            val dobDate = Date(this.dob)
            val now = Calendar.getInstance()
            val dobCal = Calendar.getInstance().apply { time = dobDate }
            var age = now.get(Calendar.YEAR) - dobCal.get(Calendar.YEAR)
            if (now.get(Calendar.DAY_OF_YEAR) < dobCal.get(Calendar.DAY_OF_YEAR)) age--
            "$age yrs"
        } catch (e: Exception) {
            "N/A"
        }
    }
}