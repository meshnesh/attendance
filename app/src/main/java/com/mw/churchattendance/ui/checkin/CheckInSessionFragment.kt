package com.mw.churchattendance.ui.checkin

import android.os.Bundle
import android.text.SpannableString
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.ScanningTarget
import com.mw.churchattendance.databinding.FragmentCheckInSessionBinding
import com.mw.churchattendance.util.NfcTagScannedListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Hands a family tags for today. Nothing scanned here is remembered as belonging to them —
 * the fob and wristbands go back on the shelf the moment the children are collected.
 */
@AndroidEntryPoint
class CheckInSessionFragment : BaseFragment(), NfcTagScannedListener {

    private lateinit var binding: FragmentCheckInSessionBinding
    private val viewModel: CheckInSessionViewModel by viewModels()

    private val adapter by lazy {
        CheckInChildAdapter(
            onPresentToggled = viewModel::togglePresent,
            onWristbandSlotTapped = viewModel::awaitWristband
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(
            inflater, R.layout.fragment_check_in_session, container, false
        )
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.childList.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@CheckInSessionFragment.adapter
        }

        binding.cardFob.setOnClickListener { viewModel.awaitFob() }
        binding.btnClearFob.setOnClickListener { viewModel.clearFob() }
        binding.btnComplete.setOnClickListener { viewModel.submit() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::render) }
                launch { viewModel.events.collect(::handleEvent) }
            }
        }

        viewModel.load(requireArguments().getString(ARG_PARENT_ID).orEmpty())
    }

    private fun render(state: CheckInUiState) {
        binding.tvParentName.text = state.parent?.name.orEmpty()
        binding.tvParentPhone.text = state.parent?.phone.orEmpty()

        val awaitingFob = state.awaiting is ScanningTarget.Fob
        binding.tvFobValue.text = when {
            awaitingFob -> getString(R.string.waiting_for_scan)
            state.fobId != null -> "Fob ·${state.fobId.takeLast(6)}"
            else -> getString(R.string.tap_to_scan_fob)
        }
        binding.tvFobValue.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                when {
                    awaitingFob -> R.color.color_primary
                    state.fobId != null -> R.color.status_green
                    else -> R.color.label_text
                }
            )
        )
        binding.btnClearFob.visibility =
            if (state.fobId != null && !awaitingFob) View.VISIBLE else View.GONE

        val awaitingChildId = (state.awaiting as? ScanningTarget.Wristband)?.childId
        adapter.submit(state.slots, awaitingChildId)

        // A child filtered out by this phone's room must be named, not just missing.
        binding.tvChildrenHeader.text = if (state.roomsNotShown.isEmpty()) {
            getString(R.string.children)
        } else {
            getString(R.string.checkin_other_rooms, state.roomsNotShown.joinToString(", "))
        }

        binding.tvScanHint.visibility = if (state.awaiting != null) View.VISIBLE else View.GONE
        binding.btnComplete.isEnabled = state.readyToSubmit && !state.saving
    }

    private fun handleEvent(event: CheckInSessionViewModel.CheckInEvent) {
        when (event) {
            is CheckInSessionViewModel.CheckInEvent.Message ->
                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()

            is CheckInSessionViewModel.CheckInEvent.Completed -> showSuccessDialog(
                SpannableString(
                    "${event.childrenCheckedIn} checked in. " +
                        "Fob ·${event.fobId.takeLast(6)} is on loan until they are collected."
                ),
                getString(R.string.dialog_success),
                true
            ) {
                dialog?.dismiss()
                findNavController().popBackStack(R.id.homeFragment, false)
            }
        }
    }

    override fun onNfcTagScanned(tagId: String) {
        viewModel.onTagScanned(tagId)
    }

    companion object {
        const val ARG_PARENT_ID = "arg_parent_id"
    }
}
