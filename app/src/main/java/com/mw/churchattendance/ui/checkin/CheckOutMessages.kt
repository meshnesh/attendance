package com.mw.churchattendance.ui.checkin

import android.text.SpannableString
import android.widget.Toast
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.CheckOutResult

/**
 * A parent collects children one class at a time, so the message after each hand-over has to
 * say whether they are done. While anyone is still in class the parent keeps the fob; once the
 * last child is out the fob is church property again and the desk should take it back.
 */
fun BaseFragment.reportCollection(names: String, result: CheckOutResult.Success) {
    if (result.fobReturned) {
        val fob = result.tagsReturned.lastOrNull()?.takeLast(6).orEmpty()
        showSuccessDialog(
            SpannableString(
                "$names collected. That was the last child — take the fob back" +
                    (if (fob.isNotBlank()) " (·$fob)" else "") +
                    ", it is available for another family."
            ),
            getString(R.string.dialog_success),
            true
        ) { dialog?.dismiss() }
    } else {
        Toast.makeText(
            requireContext(),
            "$names collected · ${result.remainingInside} still in class — parent keeps the fob",
            Toast.LENGTH_LONG
        ).show()
    }
}
