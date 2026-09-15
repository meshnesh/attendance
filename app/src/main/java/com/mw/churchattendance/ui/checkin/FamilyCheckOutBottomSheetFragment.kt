package com.mw.churchattendance.ui.checkin

import android.os.Bundle
import android.text.SpannableString
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseBottomSheetDialogFragment
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.databinding.FragmentFamilyCheckoutBottomSheetBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Opened when a fob or wristband is scanned at the desk. Checking the children out releases
 * every tag the family is holding, which is what makes those tags reusable by the next family.
 */
@AndroidEntryPoint
class FamilyCheckOutBottomSheetFragment : BaseBottomSheetDialogFragment() {

    private lateinit var binding: FragmentFamilyCheckoutBottomSheetBinding
    private val viewModel: FamilyCheckOutViewModel by viewModels()

    private lateinit var parent: Parent
    private var scannedTagId: String? = null
    private var restrictToChildId: String? = null

    /** Reports the outcome to the host screen, which owns the follow-up message. */
    var onCheckedOut: ((names: String, result: CheckOutResult.Success) -> Unit)? = null

    private val adapter by lazy { CheckOutChildAdapter(viewModel::toggle) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(
            inflater, R.layout.fragment_family_checkout_bottom_sheet, container, false
        )

        parent = requireArguments().getParcelable(ARG_PARENT)!!
        scannedTagId = requireArguments().getString(ARG_TAG_ID)
        restrictToChildId = requireArguments().getString(ARG_CHILD_ID)

        binding.tvParentName.text = parent.name
        binding.tvParentPhone.text = parent.phone
        binding.tvTagLine.text = scannedTagId?.let {
            "Tag ·${it.takeLast(6)} — on loan to this family today"
        }.orEmpty()

        binding.childList.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@FamilyCheckOutBottomSheetFragment.adapter
        }

        binding.btnCancel.setOnClickListener { dismiss() }
        binding.btnCheckout.setOnClickListener { confirm() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.parent.collect { parent ->
                val collectors = parent?.authorisedCollectors.orEmpty()
                binding.tvAuthorised.visibility =
                    if (collectors.isEmpty()) View.GONE else View.VISIBLE
                binding.tvAuthorised.text =
                    getString(R.string.authorised_list, collectors.joinToString(", "))

                val notes = parent?.collectionNotes.orEmpty()
                binding.tvCollectionNotes.visibility =
                    if (notes.isBlank()) View.GONE else View.VISIBLE
                binding.tvCollectionNotes.text = notes

                // Suggestions, not a closed list: typing a name nobody recorded has to stay
                // possible, it just gets questioned below.
                binding.etCollectedBy.setAdapter(
                    ArrayAdapter(
                        requireContext(),
                        android.R.layout.simple_list_item_1,
                        listOfNotNull(parent?.name) + collectors
                    )
                )
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.childrenInOtherRooms.collect { rooms ->
                binding.tvOtherRooms.visibility = if (rooms.isEmpty()) View.GONE else View.VISIBLE
                binding.tvOtherRooms.text =
                    getString(R.string.checkout_other_rooms, rooms.joinToString(", "))
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.rows.collect { rows ->
                adapter.submit(rows)
                val empty = rows.isEmpty()
                binding.tvEmpty.visibility = if (empty) View.VISIBLE else View.GONE
                binding.childList.visibility = if (empty) View.GONE else View.VISIBLE
                // Distinguish "this family has nobody inside" from "nobody from this family
                // is in *this* room" — they call for opposite actions from the helper.
                binding.tvEmpty.text = if (viewModel.childrenInOtherRooms.value.isEmpty()) {
                    getString(R.string.nobody_checked_in)
                } else {
                    getString(
                        R.string.checkout_other_rooms,
                        viewModel.childrenInOtherRooms.value.joinToString(", ")
                    )
                }
                binding.tvPrompt.text = when {
                    rows.isEmpty() -> getString(R.string.who_is_leaving)
                    rows.size == 1 -> getString(R.string.who_is_leaving)
                    else -> "${rows.size} still in class — tick who you are handing over"
                }
                binding.btnCheckout.isEnabled = rows.any { it.selected }
            }
        }

        viewModel.load(parent.parentId, restrictToChildId)

        return binding.root
    }

    private fun confirm() {
        val selected = viewModel.selectedChildIds()
        if (selected.isEmpty()) {
            Toast.makeText(requireContext(), "Select at least one child", Toast.LENGTH_SHORT).show()
            return
        }
        val names = viewModel.selectedNames().joinToString(", ")

        // Blank means the registered parent, which is the overwhelmingly common case and should
        // not need typing at a door with a queue behind it.
        val typed = binding.etCollectedBy.text?.toString()?.trim().orEmpty()
        val collectedBy = typed.ifBlank { parent.name }

        val warning = if (viewModel.isUnexpectedCollector(typed)) {
            getString(R.string.not_on_collector_list, typed) + "\n\n"
        } else {
            ""
        }

        showStyledMessageDialog(
            "Confirm",
            SpannableString(
                warning +
                    "Hand $names over to $collectedBy? Their wristband goes back to the pool."
            ),
            null,
            getString(R.string.yes_confirm),
            getString(R.string.no_cancel)
        ) {
            dialog?.dismiss()
            viewModel.checkOut(parent.parentId, selected, collectedBy) { result ->
                when (result) {
                    is CheckOutResult.Success -> {
                        val handler = onCheckedOut
                        dismiss()
                        handler?.invoke(names, result)
                    }

                    is CheckOutResult.Failure ->
                        Toast.makeText(requireContext(), result.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    companion object {
        private const val ARG_PARENT = "arg_parent"
        private const val ARG_TAG_ID = "arg_tag_id"
        private const val ARG_CHILD_ID = "arg_child_id"

        /** Fob scan: the whole family is eligible to leave. */
        fun forFamily(parent: Parent, tagId: String) = FamilyCheckOutBottomSheetFragment().apply {
            arguments = bundleOf(ARG_PARENT to parent, ARG_TAG_ID to tagId)
        }

        /** Wristband scan: only that child. */
        fun forChild(parent: Parent, child: Child, tagId: String) =
            FamilyCheckOutBottomSheetFragment().apply {
                arguments = bundleOf(
                    ARG_PARENT to parent,
                    ARG_TAG_ID to tagId,
                    ARG_CHILD_ID to child.childId
                )
            }
    }
}
