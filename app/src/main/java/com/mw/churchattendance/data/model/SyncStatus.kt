package com.mw.churchattendance.data.model

/**
 * What the desk needs to know about whether its work has left the building.
 *
 * A check-in is safe the moment it is written — Firestore persists it to an on-disk queue that
 * survives process death and replays when the network returns — but "safe" and "synced" are not
 * the same thing. Without somewhere to show the difference, a helper on a dead connection has no
 * way to tell a queued check-in from a lost one, and re-scans a child who is already inside.
 */
data class SyncStatus(
    /** Attendance rows written on this device that the backend has not acknowledged yet. */
    val pendingCheckIns: Int = 0,

    /** Tag claims and returns not yet acknowledged. */
    val pendingTags: Int = 0,

    /** True while Firestore is answering entirely from its local store — i.e. no usable signal. */
    val offline: Boolean = false,

    /**
     * Set when Firestore *rejected* a write outright: the rules refused it, or the document was
     * malformed. Losing the network is not a rejection, so anything here is a real fault that
     * will not fix itself by waiting.
     */
    val lastError: String? = null
) {
    val hasPending: Boolean get() = pendingCheckIns > 0 || pendingTags > 0
}
