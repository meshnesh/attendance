package com.mw.churchattendance.data.local.entity.parent

import android.os.Parcelable
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.parcelize.Parcelize

@Parcelize
@Entity(tableName = "parents")
data class Parent(
    @PrimaryKey val fobId: String,
    val name: String,
    val phone: String
): Parcelable