package com.mw.churchattendance.data.local.entity

import android.os.Parcelable
import androidx.room.Embedded
import androidx.room.Relation
import com.mw.churchattendance.data.local.entity.child.Child
import com.mw.churchattendance.data.local.entity.parent.Parent
import kotlinx.parcelize.Parcelize

@Parcelize
data class ChildWithParent(
    @Embedded val child: Child,
    @Relation(
        parentColumn = "parentFobId",
        entityColumn = "fobId"
    )
    val parent: Parent
): Parcelable