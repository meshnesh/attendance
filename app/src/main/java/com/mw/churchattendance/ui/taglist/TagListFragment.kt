package com.mw.churchattendance.ui.taglist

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
import androidx.recyclerview.widget.LinearLayoutManager
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.TagPoolItem
import com.mw.churchattendance.databinding.FragmentTagListBinding
import com.mw.churchattendance.util.NfcTagScannedListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The return station. Shows the whole shelf of church hardware and who is holding each piece,
 * and lets an attendant scan or tap a tag back into the pool.
 */
@AndroidEntryPoint
class TagListFragment : BaseFragment(), NfcTagScannedListener {

    private lateinit var binding: FragmentTagListBinding
    private val viewModel: TagViewModel by viewModels()
    private val adapter by lazy { TagListAdapter(::confirmReturn) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_tag_list, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.recyclerTags.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@TagListFragment.adapter
            setHasFixedSize(true)
        }

        binding.btnReleaseAll.setOnClickListener { confirmReleaseAll() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.pool.collect { pool ->
                        adapter.submit(pool)
                        binding.tvEmpty.visibility = if (pool.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    combine(viewModel.availableCount, viewModel.outCount) { free, out -> free to out }
                        .collect { (free, out) ->
                            binding.tvCounts.text =
                                "$free ${getString(R.string.tags_available).lowercase()} · " +
                                    "$out ${getString(R.string.tags_out).lowercase()}"
                            binding.btnReleaseAll.isEnabled = out > 0
                        }
                }
            }
        }
    }

    private fun confirmReturn(item: TagPoolItem) {
        showStyledMessageDialog(
            "Return tag",
            SpannableString(
                "Return ·${item.tagId.takeLast(6)} from ${item.heldBy ?: "the family"} to the pool?"
            ),
            null,
            getString(R.string.yes_confirm),
            getString(R.string.no_cancel)
        ) {
            dialog?.dismiss()
            returnTag(item.tagId)
        }
    }

    private fun returnTag(tagId: String) {
        viewModel.returnTag(tagId) { result ->
            val text = when (result) {
                is CheckOutResult.Success -> getString(R.string.tag_returned_to_pool)
                is CheckOutResult.Failure -> result.message
            }
            Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * The end-of-session sweep, with the part that matters said out loud.
     *
     * Releasing every tag also closes the attendance record of every child still checked in, and
     * those children were not collected by anybody — the record is marked `closedInBulk` to keep
     * that distinguishable. Naming them here, by name, is the last chance somebody has to notice
     * that a child is unaccounted for while there is still anyone in the building.
     */
    private fun confirmReleaseAll() {
        viewModel.stillInside { inside ->
            if (!isAdded) return@stillInside

            val warning = if (inside.isEmpty()) "" else buildString {
                append(getString(R.string.release_all_warning, inside.size))
                append("\n\n")
                append(inside.joinToString("\n") { "· ${it.name} (${it.room})" })
                append("\n\n")
            }

            showStyledMessageDialog(
                getString(R.string.release_all_tags),
                SpannableString(warning + getString(R.string.release_all_confirm)),
                null,
                getString(R.string.yes_confirm),
                getString(R.string.no_cancel)
            ) {
                dialog?.dismiss()
                viewModel.releaseAll { count ->
                    if (!isAdded) return@releaseAll
                    Toast.makeText(
                        requireContext(),
                        "$count tag(s) returned to the pool",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    /** Scanning at this screen means "this came back", whoever had it. */
    override fun onNfcTagScanned(tagId: String) {
        returnTag(tagId)
    }
}
