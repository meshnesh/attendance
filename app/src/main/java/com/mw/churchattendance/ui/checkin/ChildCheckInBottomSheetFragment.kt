package com.mw.churchattendance.ui.checkin

import android.os.Bundle
import android.text.SpannableString
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseBottomSheetDialogFragment
import com.mw.churchattendance.data.local.entity.ChildWithParent
import com.mw.churchattendance.data.model.ChildParentUiModel
import com.mw.churchattendance.databinding.FragmentChildCheckinBottomSheetBinding
import com.mw.churchattendance.ui.home.HomeViewModel
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.*

@AndroidEntryPoint
class ChildCheckInBottomSheetFragment : BaseBottomSheetDialogFragment() {

    private lateinit var binding: FragmentChildCheckinBottomSheetBinding
    private val viewModel: HomeViewModel by activityViewModels()
    private lateinit var childData: ChildParentUiModel
    lateinit var onDialogDismissListener: OnBottomSheetDismissListener

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        childData = requireArguments().getParcelable(ARG_CHILD_PARENT_DATA)!!
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(
            inflater,
            R.layout.fragment_child_checkin_bottom_sheet,
            container,
            false
        )

        binding.lifecycleOwner = viewLifecycleOwner
        binding.viewModel = viewModel

        setupUI()

        binding.btnCancel.setOnClickListener {
            dismiss()
        }

        return binding.root
    }

    private fun setupUI() {
        binding.tvChildName.text = childData.child.name
        binding.tvChildDob.text = "DOB: ${formatDate(childData.child.dob)}"
        binding.tvParentName.text = childData.parent.name
        binding.tvClass.text = childData.child.childClass
        binding.tvRegistered.text = formatDate(childData.child.dob)

        if (childData.child.isCheckedIn) {
            binding.btnCheckin.text = getString(R.string.check_out)
            binding.btnCheckin.setOnClickListener {

                showStyledMessageDialog(
                    "Confirm",
                    SpannableString("Are you sure you want Check Out  ${childData.child.name}"),
                    null,
                    resources.getString(R.string.yes_confirm),
                    resources.getString(R.string.no_cancel)
                ) {
                    viewModel.performCheckout(
                        ChildWithParent(child = childData.child, parent = childData.parent)
                    )
                    dismiss()
                }

            }
        } else {
            binding.btnCheckin.text = getString(R.string.check_in)
            binding.btnCheckin.setOnClickListener {

                showStyledMessageDialog(
                    "Confirm",
                    SpannableString("Are you sure you want Check In ${childData.child.name}"),
                    null,
                    resources.getString(R.string.yes_confirm),
                    resources.getString(R.string.no_cancel)
                ) {
                    viewModel.checkInChild(
                        ChildWithParent(child = childData.child, parent = childData.parent)
                    )
                    dismiss()
                }
            }
        }
    }

    private fun formatDate(timestamp: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    companion object {
        private const val ARG_CHILD_PARENT_DATA = "arg_child_parent_data"

        fun newInstance(
            data: ChildParentUiModel,
            onBottomSheetDismissListener: OnBottomSheetDismissListener
        ): ChildCheckInBottomSheetFragment {
            return ChildCheckInBottomSheetFragment().apply {
                arguments = bundleOf(ARG_CHILD_PARENT_DATA to data)
                this.onDialogDismissListener = onBottomSheetDismissListener
            }
        }
    }
}