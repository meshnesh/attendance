package com.mw.churchattendance.data.model

sealed class CheckInResult {
    data class Success(val childrenCheckedIn: Int, val fobId: String) : CheckInResult()
    data class Failure(val message: String) : CheckInResult()
}

sealed class CheckOutResult {
    /**
     * @param remainingInside children of this family still in class — the fob stays with the
     *   parent while this is above zero, because they have more collecting to do.
     * @param fobReturned true when the last child left and the fob went back on the shelf.
     */
    data class Success(
        val childrenCheckedOut: Int,
        val tagsReturned: List<String>,
        val remainingInside: Int = 0,
        val fobReturned: Boolean = false
    ) : CheckOutResult()

    data class Failure(val message: String) : CheckOutResult()
}
