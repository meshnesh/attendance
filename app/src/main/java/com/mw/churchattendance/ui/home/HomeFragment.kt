// HomeFragment.kt
package com.mw.churchattendance.ui.home

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseBottomSheetDialogFragment
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.ChildParentUiModel
import com.mw.churchattendance.databinding.FragmentHomeBinding
import com.mw.churchattendance.ui.checkin.ChildCheckInBottomSheetFragment
import com.mw.churchattendance.util.NfcTagScannedListener
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class HomeFragment : BaseFragment(), NfcTagScannedListener {

    lateinit var binding: FragmentHomeBinding
    private val viewModel: HomeViewModel by viewModels()

    private val bottomDialogFragmentDismissListener =
        object : BaseBottomSheetDialogFragment.OnBottomSheetDismissListener {
            override fun onDialogDismiss() {
                // Optional: viewModel.setScannedChild(null)
            }
        }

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

        binding.cdAttendance.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_attendanceListFragment)
        }
    }

    override fun onNfcTagScanned(tagId: String) {
        viewModel.checkOutByParentFob(tagId) { checkOutResult ->
            if (checkOutResult != null) {
                val uiModel = ChildParentUiModel(checkOutResult.child, checkOutResult.parent)
                ChildCheckInBottomSheetFragment.newInstance(
                    data = uiModel,
                    onBottomSheetDismissListener = bottomDialogFragmentDismissListener
                ).show(parentFragmentManager, null)
            } else {
                viewModel.fetchChildWithParentByWristbandId(tagId) { checkInResult ->
                    if (checkInResult != null) {
                        val uiModel = ChildParentUiModel(checkInResult.child, checkInResult.parent)
                        ChildCheckInBottomSheetFragment.newInstance(
                            data = uiModel,
                            onBottomSheetDismissListener = bottomDialogFragmentDismissListener
                        ).show(parentFragmentManager, null)
                    } else {
                        findNavController().navigate(R.id.action_homeFragment_to_profileFragment)
                    }
                }
            }
        }
    }
}