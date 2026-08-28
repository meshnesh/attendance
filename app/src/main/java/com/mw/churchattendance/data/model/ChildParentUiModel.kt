package com.mw.churchattendance.data.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class ChildParentUiModel(
    val child: Child,
    val parent: Parent
) : Parcelable
