package com.mw.churchattendance.ui.home

import android.os.Bundle
import android.text.SpannableString
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.mw.churchattendance.BuildConfig
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.SyncStatus
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.seed.SeedResult
import com.mw.churchattendance.databinding.FragmentHomeBinding
import com.mw.churchattendance.ui.checkin.FamilyCheckOutBottomSheetFragment
import com.mw.churchattendance.ui.checkin.reportCollection
import com.mw.churchattendance.ui.classroom.ClassroomPickerBottomSheetFragment
import com.mw.churchattendance.util.NfcTagScannedListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@AndroidEntryPoint
class HomeFragment : BaseFragment(), NfcTagScannedListener {

    lateinit var binding: FragmentHomeBinding
    private val viewModel: HomeViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_home, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.viewModel = viewModel
        binding.lifecycleOwner = viewLifecycleOwner

        // The avatar is the account menu: it names who is signed in and offers the way out.
        binding.profileIcon.setOnClickListener { confirmSignOut() }

        // Demo data lives behind a long-press on a debug build and nowhere else. It used to run
        // by itself on first sign-in, which wrote fifty invented families into whatever project
        // the app was pointed at — including a real one.
        if (BuildConfig.DEBUG) {
            binding.profileIcon.setOnLongClickListener {
                showDemoDataMenu()
                true
            }
        }

        binding.cdPressure.setOnClickListener {          // Check In
            findNavController().navigate(R.id.action_homeFragment_to_rkidsFragment)
        }
        binding.cardProducts.setOnClickListener {         // Register
            findNavController().navigate(R.id.action_homeFragment_to_profileFragment)
        }
        binding.cdAssemblies.setOnClickListener {         // Tag Pool
            findNavController().navigate(R.id.action_homeFragment_to_tagListFragment)
        }
        binding.cdAttendance.setOnClickListener {         // Attendance
            findNavController().navigate(R.id.action_homeFragment_to_attendanceFragment)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.staffName.collect { name ->
                        binding.greeting.text = if (name.isNullOrBlank()) {
                            getString(R.string.greeting_fallback)
                        } else {
                            getString(R.string.greeting_hi, name.substringBefore(' '))
                        }
                    }
                }
            }
        }

        // Tapping the banner clears a rejection once it has been read. A pending-write banner
        // has nothing to acknowledge, so it clears itself when the queue drains.
        binding.syncBanner.setOnClickListener { viewModel.dismissSyncError() }

        binding.promotionBanner.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_promotionsFragment)
        }

        binding.roomChip.setOnClickListener {
            ClassroomPickerBottomSheetFragment()
                .show(parentFragmentManager, ClassroomPickerBottomSheetFragment.TAG)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.selectedRoom.collect { room ->
                    binding.roomChipText.text = room ?: getString(R.string.all_rooms)
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.syncStatus.collect { renderSyncStatus(it) }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.pendingPromotions.collect { pending ->
                    binding.promotionBanner.visibility =
                        if (pending.isEmpty()) View.GONE else View.VISIBLE
                    binding.promotionBannerText.text =
                        getString(R.string.promotions_pending, pending.size)
                }
            }
        }

        // A revoked account keeps a live session until it is told otherwise, so the roster is
        // re-checked on launch and the desk is handed back to the sign-in screen if it fails.
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.revoked.collect { revoked ->
                    if (!revoked) return@collect
                    Toast.makeText(
                        requireContext(), R.string.access_revoked, Toast.LENGTH_LONG
                    ).show()
                    findNavController().navigate(R.id.action_homeFragment_to_loginFragment)
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(viewModel.checkedInCount, viewModel.tagsOutCount) { inside, out ->
                    inside to out
                }.collect { (inside, out) ->
                    binding.scanSubtitle.text = if (inside == 0 && out == 0) {
                        getString(R.string.home_scan_subtitle)
                    } else {
                        "$inside inside · $out tag(s) out"
                    }
                    binding.tvCheckInSub.text = when {
                        inside == 0 -> getString(R.string.home_check_in_sub)
                        // Naming the room matters once the count is filtered: "2 inside" on a
                        // crèche handset and on the front desk mean different things.
                        viewModel.selectedRoom.value != null ->
                            "$inside in ${viewModel.selectedRoom.value}"
                        else -> "$inside child(ren) inside"
                    }
                    binding.tvTagPoolSub.text = if (out == 0) {
                        getString(R.string.home_tag_pool_sub)
                    } else {
                        "$out tag(s) out"
                    }
                }
            }
        }
    }

    /**
     * Says where the desk's work currently is.
     *
     * The wording matters more than it looks. A queued check-in is written and durable — it is
     * waiting, not lost — and a helper who reads anything resembling "failed" will scan the
     * child again and create a duplicate. Only an outright rejection gets alarming language,
     * because only a rejection will still be there tomorrow.
     */
    private fun renderSyncStatus(status: SyncStatus) {
        val parts = buildList {
            if (status.pendingCheckIns > 0) {
                add(resources.getQuantityString(
                    R.plurals.sync_check_ins, status.pendingCheckIns, status.pendingCheckIns
                ))
            }
            if (status.pendingTags > 0) {
                add(resources.getQuantityString(
                    R.plurals.sync_tag_changes, status.pendingTags, status.pendingTags
                ))
            }
        }
        val queued = parts.joinToString(" · ")

        val message = when {
            status.lastError != null -> getString(R.string.sync_error, status.lastError)
            status.offline && queued.isNotEmpty() -> getString(R.string.sync_offline_pending, queued)
            status.offline -> getString(R.string.sync_offline_clear)
            queued.isNotEmpty() -> getString(R.string.sync_pending, queued)
            else -> null
        }

        binding.syncBanner.visibility = if (message == null) View.GONE else View.VISIBLE
        binding.syncBannerText.text = message.orEmpty()
        binding.syncBanner.setCardBackgroundColor(
            requireContext().getColor(
                if (status.lastError != null) R.color.color_error else R.color.color_secondary
            )
        )
        binding.syncBannerText.setTextColor(
            requireContext().getColor(
                if (status.lastError != null) R.color.white else R.color.black
            )
        )
    }

    private fun confirmSignOut() {
        val name = viewModel.staffName.value?.let { " $it" }.orEmpty()
        showStyledMessageDialog(
            "Signed in as${name.ifBlank { " staff" }}",
            SpannableString(getString(R.string.sign_out_confirm)),
            null,
            getString(R.string.sign_out),
            getString(R.string.cancel)
        ) {
            dialog?.dismiss()
            viewModel.signOut()
            findNavController().navigate(R.id.action_homeFragment_to_loginFragment)
        }
    }

    /**
     * A scan says nothing about who owns the tag — only who is holding it today.
     *
     *  - fob out with a family  → open collection, releasing their tags
     *  - wristband on a child   → collect that child
     *  - tag nobody is holding  → it is stock; go find the family to hand it to
     */
    override fun onNfcTagScanned(tagId: String) {
        viewModel.resolveTag(tagId) { resolution ->
            // Log the verdict, never the family behind it.
            if (BuildConfig.DEBUG) {
                Log.d("NFC_SCAN", "home resolved ·${tagId.takeLast(6)} -> ${resolution.javaClass.simpleName}")
            }
            if (!isAdded) return@resolveTag
            when (resolution) {
                is TagResolution.Fob -> if (resolution.checkedInChildren.isEmpty()) {
                    // Nobody left to collect, so the fob is just being handed back.
                    viewModel.returnTag(tagId) {
                        Toast.makeText(
                            requireContext(),
                            "${resolution.parent.name} has nobody checked in — " +
                                "fob ·${tagId.takeLast(6)} returned to the pool",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    FamilyCheckOutBottomSheetFragment
                        .forFamily(resolution.parent, tagId)
                        .apply { onCheckedOut = { names, result -> reportCollection(names, result) } }
                        .show(parentFragmentManager, TAG_CHECKOUT)
                }

                is TagResolution.Wristband -> FamilyCheckOutBottomSheetFragment
                    .forChild(resolution.parent, resolution.child, tagId)
                    .apply { onCheckedOut = { names, result -> reportCollection(names, result) } }
                    .show(parentFragmentManager, TAG_CHECKOUT)

                is TagResolution.Available -> {
                    Toast.makeText(
                        requireContext(),
                        "Tag ·${tagId.takeLast(6)} is free — pick the family to hand it to",
                        Toast.LENGTH_LONG
                    ).show()
                    findNavController().navigate(R.id.action_homeFragment_to_rkidsFragment)
                }
            }
        }
    }

    private fun showDemoDataMenu() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.demo_data)
            .setItems(
                arrayOf(getString(R.string.seed_demo), getString(R.string.wipe_demo))
            ) { _, which ->
                if (which == 0) confirmSeedDemo() else viewModel.wipeDemo(::reportSeed)
            }
            .show()
    }

    private fun confirmSeedDemo() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.seed_demo)
            .setMessage(R.string.seed_demo_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.yes_confirm) { _, _ -> viewModel.seedDemo(::reportSeed) }
            .show()
    }

    private fun reportSeed(result: SeedResult) {
        if (!isAdded) return
        val message = when (result) {
            is SeedResult.Seeded -> getString(R.string.seeded_demo, result.children)
            is SeedResult.Wiped -> getString(R.string.wiped_demo, result.documents)
            is SeedResult.Refused -> result.message
        }
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAG_CHECKOUT = "family_checkout"
    }
}
