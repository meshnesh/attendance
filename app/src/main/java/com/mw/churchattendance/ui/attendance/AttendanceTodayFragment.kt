package com.mw.churchattendance.ui.attendance

import android.os.Bundle
import android.text.SpannableString
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.model.Attendance
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.databinding.FragmentTodayAttendanceBinding
import com.mw.churchattendance.ui.checkin.FamilyCheckOutBottomSheetFragment
import com.mw.churchattendance.ui.checkin.reportCollection
import com.mw.churchattendance.util.NfcTagScannedListener
import com.mw.churchattendance.util.recyclerview.RecyclerViewClickListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The class register, and in practice the collection desk: a parent walks to each room with the
 * family fob, and the helper in that room scans it to hand over just the child who belongs there.
 */
@AndroidEntryPoint
class AttendanceTodayFragment : BaseFragment(), RecyclerViewClickListener, NfcTagScannedListener {

    lateinit var binding: FragmentTodayAttendanceBinding
    private val viewModel: AttendanceViewModel by viewModels()
    private val attendanceAdapter by lazy { AttendanceAdapter(this) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        super.onCreateView(inflater, container, savedInstanceState)
        binding = DataBindingUtil.inflate(
            inflater, R.layout.fragment_today_attendance, container, false
        )
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // One column. This was a two-column grid, and the card it lays out is a full-width
        // record — name, parent, class, check-in time, then the tag ids. At half the screen
        // there was nothing to wrap into: the tag ids broke one character per line and the
        // child's name collided with the "View Details" link. A register is a list.
        binding.attendanceList.apply {
            adapter = attendanceAdapter
            layoutManager = LinearLayoutManager(requireContext())
            setHasFixedSize(true)
        }

        lifecycleScope.launch {
            viewModel.todaysAttendance.collect { list ->
                attendanceAdapter.updateAttendance(list)
                binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.selectedRoom.collect { room ->
                binding.tvTitle.text = room?.let { getString(R.string.todays_register_room, it) }
                    ?: getString(R.string.today_s_attendance)
            }
        }
    }

    /**
     * Scanning here is the collection gesture. Only the family fob opens the hand-over sheet —
     * a wristband alone is not proof a parent is present.
     */
    override fun onNfcTagScanned(tagId: String) {
        viewModel.resolveTag(tagId) { resolution ->
            if (!isAdded) return@resolveTag
            when (resolution) {
                is TagResolution.Fob -> if (resolution.checkedInChildren.isEmpty()) {
                    toast("${resolution.parent.name} has nobody left in class")
                } else {
                    openCollectionSheet(resolution, tagId)
                }

                is TagResolution.Wristband -> toast(
                    "That is ${resolution.child.name}'s wristband — scan " +
                        "${resolution.parent.name}'s fob to collect"
                )

                is TagResolution.Available ->
                    toast("Tag ·${tagId.takeLast(6)} is not out with anyone")
            }
        }
    }

    private fun openCollectionSheet(resolution: TagResolution.Fob, tagId: String) {
        FamilyCheckOutBottomSheetFragment
            .forFamily(resolution.parent, tagId)
            .apply { onCheckedOut = { names, result -> reportCollection(names, result) } }
            .show(parentFragmentManager, "class_collection")
    }

    /** Tapping a row shows the record. Collection stays gated behind the fob. */
    override fun onClick(data: Any?) {
        val item = data as? Attendance ?: return
        viewModel.getActiveWristband(item.childId) { wristband ->
            if (!isAdded) return@getActiveWristband
            val stillInside = item.checkOutTime == null
            val details = buildString {
                append("Class: ${item.className}\n")
                append("Parent: ${item.parentName}\n")
                append("Checked in: ${time(item.checkInTime)}\n")
                if (stillInside) {
                    append("Wristband: ${wristband?.let { "·${it.takeLast(6)}" } ?: "none"}\n")
                    append("Fob: ${item.fobId?.let { "·${it.takeLast(6)}" } ?: "none"}\n\n")
                    append("Scan the family fob to hand this child over.")
                } else {
                    append("Collected: ${time(item.checkOutTime)}\n")
                    append("Tags used: band ${short(item.wristbandId)}, fob ${short(item.fobId)}")
                }
            }
            showSuccessDialog(SpannableString(details), item.childName, false) {
                dialog?.dismiss()
            }
        }
    }

    private fun short(tagId: String?) = tagId?.let { "·${it.takeLast(6)}" } ?: "—"

    private fun time(ms: Long?) = ms?.let {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it))
    } ?: "—"

    private fun toast(text: String) =
        Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()
}
