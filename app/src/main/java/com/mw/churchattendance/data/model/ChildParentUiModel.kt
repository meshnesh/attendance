package com.mw.churchattendance.data.model

import android.os.Parcelable
import com.mw.churchattendance.data.local.entity.child.Child
import com.mw.churchattendance.data.local.entity.parent.Parent
import kotlinx.parcelize.Parcelize

@Parcelize
data class ChildParentUiModel(
    val child: Child,
    val parent: Parent
) : Parcelable
