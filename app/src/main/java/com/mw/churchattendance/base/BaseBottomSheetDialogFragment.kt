package com.mw.churchattendance.base

import androidx.appcompat.app.AlertDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.mw.churchattendance.R
import com.mw.churchattendance.util.customViews.ProgressBarDialog

abstract class BaseBottomSheetDialogFragment : BottomSheetDialogFragment() {

    interface OnBottomSheetDismissListener{
        fun onDialogDismiss()
    }

    interface OnBottomSheetItemClickListener {
        fun onItemSelected(checkedItemId: Int)
        fun onConfirmClicked(checkedItemId: Int)
    }
}