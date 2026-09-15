package com.mw.churchattendance.util

import com.mw.churchattendance.data.model.Child

/**
 * Kept as the name the UI already calls, now delegating to [AgeBanding].
 *
 * The banding moved because [Child] has to derive its own room and could not import a file that
 * imports [Child] back. What is left here is the convenience surface, not the rule.
 */
object UtilsMethods {

    val CLASSROOMS: List<String> get() = AgeBanding.CLASSROOMS

    fun getClassNameFromDob(dobMillis: Long): String = AgeBanding.classForDob(dobMillis)

    fun Child.getAgeFromDob(): String = ageLabel
}
