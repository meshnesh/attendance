package com.mw.churchattendance.ui.profile

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.databinding.DataBindingUtil
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseBottomSheetDialogFragment
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.databinding.FragmentChildEditBinding
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Edits one child: name, date of birth, room, and the two things a room helper has to be told
 * before they take them.
 *
 * Deliberately not a nav destination. A correction is a ten-second job done with the family
 * standing at the desk, and losing the family screen behind a full-screen push makes it feel
 * like more of an undertaking than it is.
 */
@AndroidEntryPoint
class ChildEditBottomSheetFragment : BaseBottomSheetDialogFragment() {

    private lateinit var binding: FragmentChildEditBinding

    /** Name, dob, classOverride, allergies, notes. */
    var onSaved: ((String, Long, String?, String, String) -> Unit)? = null

    private var dob: Long = 0L

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(
            inflater, R.layout.fragment_child_edit, container, false
        )
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val child = requireArguments().getParcelable<Child>(ARG_CHILD) ?: return
        val rooms = requireArguments().getStringArrayList(ARG_ROOMS).orEmpty()

        dob = child.dob
        binding.etName.setText(child.name)
        binding.etAllergies.setText(child.allergies)
        binding.etNotes.setText(child.notes)
        renderDob()

        RoomChoices.bind(binding.acRoom, requireContext(), rooms, dob, child.classOverride)

        binding.tvDob.setOnClickListener { pickDob() }
        binding.btnDone.setOnClickListener { save() }
    }

    private fun save() {
        val name = binding.etName.text.toString().trim()
        if (name.isBlank()) {
            Toast.makeText(requireContext(), R.string.name_required, Toast.LENGTH_SHORT).show()
            return
        }
        if (dob <= 0L) {
            Toast.makeText(requireContext(), R.string.dob_required, Toast.LENGTH_SHORT).show()
            return
        }

        onSaved?.invoke(
            name,
            dob,
            RoomChoices.selectedOverride(binding.acRoom, requireContext()),
            binding.etAllergies.text.toString().trim(),
            binding.etNotes.text.toString().trim()
        )
        dismiss()
    }

    private fun pickDob() {
        val calendar = Calendar.getInstance().apply { if (dob > 0L) timeInMillis = dob }

        DatePickerDialog(
            requireContext(),
            { _, year, month, dayOfMonth ->
                calendar.set(year, month, dayOfMonth)
                dob = calendar.timeInMillis
                renderDob()
                // The "follow age" entry names the band, so it has to be rebuilt when the date
                // that decides that band changes. Whatever the user had picked is preserved.
                RoomChoices.bind(
                    binding.acRoom, requireContext(),
                    requireArguments().getStringArrayList(ARG_ROOMS).orEmpty(),
                    dob,
                    RoomChoices.selectedOverride(binding.acRoom, requireContext())
                )
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
    }

    private fun renderDob() {
        binding.tvDob.text = if (dob <= 0L) {
            getString(R.string.select_date_of_birth)
        } else {
            SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(dob)
        }
    }

    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return

        sheet.setBackgroundResource(android.R.color.transparent)
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    companion object {
        const val TAG = "child_edit"
        private const val ARG_CHILD = "child"
        private const val ARG_ROOMS = "rooms"

        fun of(child: Child, rooms: List<String>) = ChildEditBottomSheetFragment().apply {
            arguments = Bundle().apply {
                putParcelable(ARG_CHILD, child)
                putStringArrayList(ARG_ROOMS, ArrayList(rooms))
            }
        }
    }
}
