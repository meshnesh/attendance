package com.mw.churchattendance.base

import android.text.Spannable
import androidx.appcompat.app.AlertDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.mw.churchattendance.R
import com.mw.churchattendance.util.customViews.ProgressBarDialog
import com.mw.churchattendance.util.messageDialog

abstract class BaseBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private var messageDialog: AlertDialog? = null
    var dialog: AlertDialog? = null

    interface OnBottomSheetDismissListener{
        fun onDialogDismiss()
    }

    interface OnBottomSheetItemClickListener {
        fun onItemSelected(checkedItemId: Int)
        fun onConfirmClicked(checkedItemId: Int)
    }

    fun showMessageDialog(
        messageText: String,
        positiveText: String,
        iconId: Int?,
        callback: () -> Unit
    ) {
        if (messageDialog != null && messageDialog!!.isShowing) messageDialog?.dismiss()

        messageDialog = messageDialog {

            if (iconId != null) drawableIcon = iconId

            message.text = messageText
            positiveButton.text = positiveText

            positiveButtonClickListener {
                dialog?.dismiss()
                callback()
            }

            cancelable = false
        }
        messageDialog?.show()
    }

    fun showStyledMessageDialog(
        titleText: String,
        messageText: Spannable,
        icon: Int? = null,
        positiveText: String,
        negativeText: String,
        callback: () -> Unit
    ) {
        if (dialog != null) dialog?.dismiss()

        dialog = messageDialog {
            cancelable = false
            when {
                icon != null -> drawableIcon = icon
            }
            updateDialog(titleText, messageText, positiveText, negativeText)
            positiveButtonClickListener { callback() }
            negativeButtonClickListener { this.dialog?.dismiss() }
        }
        dialog?.show()
    }
}