package com.mw.churchattendance.ui.profile

import android.app.DatePickerDialog
import android.os.Bundle
import android.text.SpannableString
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.chip.Chip
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.databinding.FragmentAddChildBinding
import com.mw.churchattendance.ui.taglist.TagViewModel
import com.mw.churchattendance.util.UtilsMethods
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Registers people, not hardware. A family has no fob or wristband of their own — those are
 * handed out at the desk each session and returned before they go home.
 */
@AndroidEntryPoint
class ProfileFragment : BaseFragment() {

    lateinit var binding: FragmentAddChildBinding
    private var selectedDob: Long? = null
    private val pendingChildren = mutableListOf<Child>()

    private val viewModel: TagViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_add_child, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvDob.setOnClickListener { showDatePicker() }

        binding.btnAddChild.setOnClickListener {
            stageCurrentChild()?.let { child ->
                pendingChildren += child
                addChildChip(child)
                clearChildFields()
            }
        }

        binding.btnSave.setOnClickListener { save() }
    }

    /** Pulls the child fields into a Child, or null with a toast if something is missing. */
    private fun stageCurrentChild(): Child? {
        val name = binding.etChildName.text.toString().trim()
        val childClass = binding.etChildClass.text.toString().trim()
        val dob = selectedDob

        if (name.isBlank() || dob == null || childClass.isBlank()) {
            Toast.makeText(
                requireContext(),
                "Child name, date of birth and class are required",
                Toast.LENGTH_SHORT
            ).show()
            return null
        }
        return Child(name = name, dob = dob, childClass = childClass, parentId = "")
    }

    private fun addChildChip(child: Child) {
        val chip = Chip(requireContext()).apply {
            text = "${child.name} · ${child.childClass}"
            isCloseIconVisible = true
            setOnCloseIconClickListener {
                pendingChildren.remove(child)
                binding.chipsChildren.removeView(this)
            }
        }
        binding.chipsChildren.addView(chip)
    }

    private fun clearChildFields() {
        binding.etChildName.setText("")
        binding.etChildClass.setText("")
        binding.tvDob.setText(R.string.select_date_of_birth)
        selectedDob = null
    }

    private fun save() {
        val parentName = binding.etParentName.text.toString().trim()
        val parentPhone = binding.etParentPhone.text.toString().trim()

        if (parentName.isBlank() || parentPhone.isBlank()) {
            Toast.makeText(requireContext(), "Parent name and phone are required", Toast.LENGTH_SHORT)
                .show()
            return
        }

        // Whatever is still in the form counts as the last child.
        val children = pendingChildren.toMutableList()
        if (binding.etChildName.text.toString().isNotBlank()) {
            stageCurrentChild()?.let { children += it } ?: return
        }
        if (children.isEmpty()) {
            Toast.makeText(requireContext(), "Add at least one child", Toast.LENGTH_SHORT).show()
            return
        }

        val parent = Parent(name = parentName, phone = parentPhone)
        viewModel.registerFamily(parent, children) {
            showSuccessDialog(
                SpannableString(
                    "$parentName registered with ${children.size} child(ren). " +
                        "Hand out tags when they check in."
                ),
                getString(R.string.dialog_success),
                true
            ) {
                dialog?.dismiss()
                findNavController().navigateUp()
            }
        }
    }

    private fun showDatePicker() {
        val calendar = Calendar.getInstance()

        val datePicker = DatePickerDialog(
            requireContext(),
            { _, year, month, dayOfMonth ->
                calendar.set(year, month, dayOfMonth)
                selectedDob = calendar.timeInMillis

                binding.tvDob.text = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
                    .format(calendar.time)
                binding.etChildClass.setText(UtilsMethods.getClassNameFromDob(selectedDob!!))
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )

        datePicker.datePicker.maxDate = System.currentTimeMillis()
        datePicker.show()
    }
}
