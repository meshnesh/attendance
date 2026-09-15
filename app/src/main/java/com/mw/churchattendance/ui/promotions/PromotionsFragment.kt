package com.mw.churchattendance.ui.promotions

import android.os.Bundle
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
import com.mw.churchattendance.databinding.FragmentPromotionsBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Promotion Sunday, as a screen.
 *
 * A child's room is derived from their date of birth, so it changes the moment they have a
 * birthday. Acting on that immediately would move children mid-service, on whatever Sunday
 * happens to follow — which is not how any church runs it. Instead the derived room is what
 * check-in and the register use straight away (so nobody is ever hidden), and this screen moves
 * the *stored* room across in one deliberate act that somebody can see before they commit to it.
 */
@AndroidEntryPoint
class PromotionsFragment : BaseFragment() {

    private lateinit var binding: FragmentPromotionsBinding
    private val viewModel: PromotionsViewModel by viewModels()
    private val adapter by lazy { PromotionAdapter() }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(inflater, R.layout.fragment_promotions, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.promotionList.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@PromotionsFragment.adapter
        }

        binding.btnApply.setOnClickListener {
            viewModel.apply { moved ->
                if (!isAdded) return@apply
                Toast.makeText(
                    requireContext(),
                    getString(R.string.promotions_applied, moved),
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.pending.collect { pending ->
                    adapter.submit(pending)
                    binding.tvCount.text = getString(R.string.promotions_pending, pending.size)
                    binding.tvEmpty.visibility =
                        if (pending.isEmpty()) View.VISIBLE else View.GONE
                    binding.btnApply.isEnabled = pending.isNotEmpty()
                }
            }
        }
    }
}
