package com.mw.churchattendance.data.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/** A parent and their registered children, assembled by the repository. */
@Parcelize
data class Family(
    val parent: Parent,
    val children: List<Child> = emptyList()
) : Parcelable
