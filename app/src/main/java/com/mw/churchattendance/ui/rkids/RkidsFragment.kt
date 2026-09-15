package com.mw.churchattendance.ui.rkids

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.databinding.FragmentRKidsBinding
import com.mw.churchattendance.ui.checkin.CheckInSessionFragment
import com.mw.churchattendance.ui.profile.ProfileFragment
import com.mw.churchattendance.util.recyclerview.RecyclerViewClickListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Family lookup. Tags no longer carry identity, so this is the way in to a check-in: find the
 * family by name or phone, then hand them tags off the shelf on the next screen.
 */
@AndroidEntryPoint
class RkidsFragment : BaseFragment(), RecyclerViewClickListener {

    lateinit var binding: FragmentRKidsBinding
    private val viewModel: RKidsViewModel by viewModels()
    private val adapter by lazy { RKidsAdapter(this, onLongPress = ::editFamily) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_r_kids, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.rKindsList.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@RkidsFragment.adapter
            setHasFixedSize(true)
        }

        binding.etSearch.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }

        binding.btnRegister.setOnClickListener {
            findNavController().navigate(R.id.action_rkidsFragment_to_profileFragment)
        }

        binding.tvEditHint.setText(R.string.room_long_press_family_hint)

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.results.collect { list ->
                    adapter.submit(list)
                    binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onClick(data: Any?) {
        val item = data as? Child ?: return
        findNavController().navigate(
            R.id.action_rkidsFragment_to_checkInSessionFragment,
            bundleOf(CheckInSessionFragment.ARG_PARENT_ID to item.parentId)
        )
    }

    /**
     * Long-press opens the family for editing.
     *
     * Deliberately not the primary tap. Lookup exists to start a check-in, and a helper with a
     * queue in front of them should never land in an edit form by aiming slightly wrong.
     */
    private fun editFamily(child: Child) {
        findNavController().navigate(
            R.id.action_rkidsFragment_to_profileFragment,
            bundleOf(ProfileFragment.ARG_PARENT_ID to child.parentId)
        )
    }
}
