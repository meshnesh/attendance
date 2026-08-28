package com.mw.churchattendance.ui.classroom

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseBottomSheetDialogFragment
import com.mw.churchattendance.databinding.FragmentClassroomPickerBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Asks which room this phone is standing in.
 *
 * The answer is a property of the handset, not of the person signed into it, so it survives
 * sign-out and is never asked again until somebody changes it.
 */
@AndroidEntryPoint
class ClassroomPickerBottomSheetFragment : BaseBottomSheetDialogFragment() {

    private lateinit var binding: FragmentClassroomPickerBinding
    private val viewModel: ClassroomPickerViewModel by viewModels()

    private val adapter by lazy {
        ClassroomAdapter { name ->
            viewModel.select(name)
            dismiss()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(
            inflater, R.layout.fragment_classroom_picker, container, false
        )

        binding.roomList.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@ClassroomPickerBottomSheetFragment.adapter
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.rows.collect { adapter.submit(it) }
        }

        return binding.root
    }

    /**
     * Opens the sheet at full height on a transparent backdrop.
     *
     * Both halves matter. Without the transparent background the sheet paints its own
     * square-cornered surface over the rounded one in the layout, so the panel looks sliced off
     * at the top; without the expanded state it opens at the default half-height peek and the
     * room list is cut short on a tall, narrow cover screen.
     */
    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?: return

        sheet.setBackgroundResource(android.R.color.transparent)
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    companion object {
        const val TAG = "classroom_picker"
    }
}
