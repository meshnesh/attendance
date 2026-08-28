package com.mw.churchattendance.data.model

/**
 * What a scanned tag means right now. Nothing here is permanent — the same physical tag
 * resolves to a different family next Sunday.
 */
sealed class TagResolution {

    /** A fob currently loaned to a family. [checkedInChildren] is who it can collect. */
    data class Fob(
        val parent: Parent,
        val checkedInChildren: List<Child>,
        val tag: NfcTag
    ) : TagResolution()

    /** A wristband currently worn by a child. */
    data class Wristband(
        val child: Child,
        val parent: Parent,
        val tag: NfcTag
    ) : TagResolution()

    /** In the pool and free to hand to anyone. */
    data class Available(val tagId: String, val tag: NfcTag?) : TagResolution()
}
