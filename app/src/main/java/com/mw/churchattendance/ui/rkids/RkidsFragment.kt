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
    private val adapter by lazy { RKidsAdapter(this) }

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
}
