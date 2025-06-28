package com.mw.churchattendance.util.customViews

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.util.Log
import android.view.LayoutInflater
import androidx.annotation.StringRes
import com.mw.churchattendance.R
import com.mw.churchattendance.databinding.ViewProgressDialogBinding

class ProgressBarDialog(context: Context) : AlertDialog(context, R.style.CustomProgressDialog) {

    private lateinit var viewBinding: ViewProgressDialogBinding

    /**
     * Start the dialog and display it on screen. The window is placed in the application
     * layer and opaque.
     *
     * @see AlertDialog.show
     */
    override fun show() {
        show(null)
    }

    /**
     * Start the dialog and display it on screen. The window is placed in the application
     * layer and opaque.
     *
     * @param messageRes Message resource identifier.
     * @see show
     */
    fun show(@StringRes messageRes: Int?) {
        try {
            super.show()
            viewBinding = ViewProgressDialogBinding.inflate(LayoutInflater.from(context))
            setContentView(viewBinding.root)
            setCanceledOnTouchOutside(false)
            setCancelable(false)

            viewBinding.isLoading = true
            viewBinding.data = context.getString(messageRes!!)
        } catch (e: java.lang.NullPointerException) {

        }
    }
}
