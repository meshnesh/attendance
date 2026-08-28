package com.mw.churchattendance.data.model

/** What the check-in screen is waiting for when the next tag touches the phone. */
sealed class ScanningTarget {
    /** The family's single fob. */
    object Fob : ScanningTarget()

    /** A wristband for one specific child. */
    data class Wristband(val childId: String) : ScanningTarget()
}
