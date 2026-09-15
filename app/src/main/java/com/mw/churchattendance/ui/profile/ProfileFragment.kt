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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.databinding.FragmentAddChildBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Registers people, not hardware. A family has no fob or wristband of their own — those are
 * handed out at the desk each session and returned before they go home.
 *
 * Doubles as the edit screen. Passed an [ARG_PARENT_ID] it loads the family and lets the desk
 * correct anything on it, which until now was impossible from the app at all: registration was
 * the only write path into `parents` and `children`, so a misspelled name was permanent.
 */
@AndroidEntryPoint
class ProfileFragment : BaseFragment() {

    lateinit var binding: FragmentAddChildBinding
    private var selectedDob: Long? = null
    private val pendingChildren = mutableListOf<Child>()

    private val viewModel: ProfileViewModel by viewModels()

    private val editingParentId: String?
        get() = arguments?.getString(ARG_PARENT_ID)?.takeIf { it.isNotBlank() }

    private val childAdapter by lazy {
        FamilyChildAdapter(onEdit = ::editChild, onRemove = ::confirmRemoveChild)
    }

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
        binding.btnAddChild.setOnClickListener { stageChild() }
        binding.btnSave.setOnClickListener { save() }

        binding.existingChildren.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = childAdapter
            isNestedScrollingEnabled = false
        }

        editingParentId?.let { enterEditMode(it) }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.rooms.collect { rooms ->
                        // Rebuilding the adapter must not silently reset a choice the user has
                        // already made, so whatever is selected is read back and re-applied.
                        RoomChoices.bind(
                            binding.etChildClass, requireContext(), rooms, selectedDob,
                            RoomChoices.selectedOverride(binding.etChildClass, requireContext())
                        )
                    }
                }
                launch {
                    viewModel.children.collect { children ->
                        childAdapter.submit(children)
                        binding.existingChildren.visibility =
                            if (children.isEmpty()) View.GONE else View.VISIBLE
                    }
                }
                launch {
                    viewModel.parent.collect { parent -> parent?.let(::fillParentFields) }
                }
            }
        }
    }

    private fun enterEditMode(parentId: String) {
        viewModel.load(parentId)
        binding.tvExistingHeader.visibility = View.VISIBLE
        binding.btnDeleteFamily.visibility = View.VISIBLE
        binding.tvChildHeader.setText(R.string.add_another_child)
        binding.btnDeleteFamily.setOnClickListener { confirmDeleteFamily(parentId) }
    }

    private fun fillParentFields(parent: Parent) {
        // Guarded: the parent flow re-emits after an edit, and overwriting fields the user is
        // part-way through typing into would silently discard the correction being made.
        if (binding.etParentName.text.isNullOrBlank()) {
            binding.etParentName.setText(parent.name)
        }
        if (binding.etParentPhone.text.isNullOrBlank()) {
            binding.etParentPhone.setText(parent.phone)
        }
        if (binding.etCollectors.text.isNullOrBlank()) {
            binding.etCollectors.setText(parent.authorisedCollectors.joinToString(", "))
        }
        if (binding.etCollectionNotes.text.isNullOrBlank()) {
            binding.etCollectionNotes.setText(parent.collectionNotes)
        }
    }

    // ------------------------------------------------------------ existing children

    private fun editChild(child: Child) {
        ChildEditBottomSheetFragment.of(child, viewModel.rooms.value).apply {
            onSaved = { name, dob, override, allergies, notes ->
                viewModel.updateChild(child.childId, name, dob, override, allergies, notes)
                Toast.makeText(requireContext(), R.string.child_updated, Toast.LENGTH_SHORT).show()
            }
        }.show(parentFragmentManager, ChildEditBottomSheetFragment.TAG)
    }

    private fun confirmRemoveChild(child: Child) {
        showStyledMessageDialog(
            getString(R.string.remove_child),
            SpannableString(getString(R.string.remove_child_confirm, child.name)),
            null,
            getString(R.string.remove),
            getString(R.string.cancel)
        ) {
            dialog?.dismiss()
            viewModel.deleteChild(child.childId) { result -> reportRemoval(result, child.name) }
        }
    }

    private fun confirmDeleteFamily(parentId: String) {
        val count = viewModel.children.value.size
        showStyledMessageDialog(
            getString(R.string.delete_family),
            SpannableString(
                getString(
                    R.string.delete_family_confirm,
                    binding.etParentName.text.toString().trim(),
                    count
                )
            ),
            null,
            getString(R.string.delete),
            getString(R.string.cancel)
        ) {
            dialog?.dismiss()
            viewModel.deleteFamily(parentId) { result ->
                if (result is CheckOutResult.Failure) {
                    Toast.makeText(requireContext(), result.message, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(requireContext(), R.string.family_deleted, Toast.LENGTH_SHORT)
                        .show()
                    findNavController().navigateUp()
                }
            }
        }
    }

    private fun reportRemoval(result: CheckOutResult, name: String) {
        if (!isAdded) return
        val message = when (result) {
            is CheckOutResult.Failure -> result.message
            is CheckOutResult.Success -> getString(R.string.child_removed, name)
        }
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }

    // --------------------------------------------------------------- new children

    /** Pulls the child fields into a Child, or null with a toast if something is missing. */
    private fun stageCurrentChild(): Child? {
        val name = binding.etChildName.text.toString().trim()
        val dob = selectedDob

        if (name.isBlank() || dob == null) {
            Toast.makeText(
                requireContext(),
                R.string.child_name_and_dob_required,
                Toast.LENGTH_SHORT
            ).show()
            return null
        }
        return Child(
            name = name,
            dob = dob,
            // Null unless somebody deliberately picked a room: an override is a standing
            // instruction to ignore this child's age from now on, and it should only exist
            // where that is what was meant.
            classOverride = RoomChoices.selectedOverride(binding.etChildClass, requireContext()),
            parentId = ""
        )
    }

    private fun stageChild() {
        stageCurrentChild()?.let { child ->
            pendingChildren += child
            addChildChip(child)
            clearChildFields()
        }
    }

    private fun addChildChip(child: Child) {
        val chip = Chip(requireContext()).apply {
            text = getString(R.string.child_chip, child.name, child.room)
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
        binding.tvDob.setText(R.string.select_date_of_birth)
        selectedDob = null
        RoomChoices.bind(
            binding.etChildClass, requireContext(), viewModel.rooms.value, null,
            currentOverride = null
        )
    }

    // ---------------------------------------------------------------------- save

    private fun save() {
        val parentName = binding.etParentName.text.toString().trim()
        val parentPhone = binding.etParentPhone.text.toString().trim()

        if (parentName.isBlank() || parentPhone.isBlank()) {
            Toast.makeText(requireContext(), R.string.parent_required, Toast.LENGTH_SHORT).show()
            return
        }

        // Whatever is still in the form counts as the last child.
        val children = pendingChildren.toMutableList()
        if (binding.etChildName.text.toString().isNotBlank()) {
            stageCurrentChild()?.let { children += it } ?: return
        }

        val collectors = binding.etCollectors.text.toString()
            .split(',').map { it.trim() }.filter { it.isNotBlank() }
        val collectionNotes = binding.etCollectionNotes.text.toString().trim()

        val parentId = editingParentId
        if (parentId != null) {
            viewModel.saveEdits(
                parentId, parentName, parentPhone, collectors, collectionNotes, children
            ) { onSaved(parentName, viewModel.children.value.size + children.size) }
            return
        }

        if (children.isEmpty()) {
            Toast.makeText(requireContext(), R.string.at_least_one_child, Toast.LENGTH_SHORT).show()
            return
        }

        val parent = Parent(
            name = parentName,
            phone = parentPhone,
            authorisedCollectors = collectors,
            collectionNotes = collectionNotes
        )
        viewModel.registerFamily(parent, children) { onSaved(parentName, children.size) }
    }

    private fun onSaved(parentName: String, childCount: Int) {
        if (!isAdded) return
        showSuccessDialog(
            SpannableString(
                if (editingParentId != null) {
                    getString(R.string.family_updated, parentName)
                } else {
                    getString(R.string.family_registered, parentName, childCount)
                }
            ),
            getString(R.string.dialog_success),
            true
        ) {
            dialog?.dismiss()
            findNavController().navigateUp()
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

                // Rebuild so the "follow age" entry names the band this date falls into.
                RoomChoices.bind(
                    binding.etChildClass, requireContext(), viewModel.rooms.value, selectedDob,
                    RoomChoices.selectedOverride(binding.etChildClass, requireContext())
                )
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )

        datePicker.datePicker.maxDate = System.currentTimeMillis()
        datePicker.show()
    }

    companion object {
        const val ARG_PARENT_ID = "arg_parent_id"
    }
}
