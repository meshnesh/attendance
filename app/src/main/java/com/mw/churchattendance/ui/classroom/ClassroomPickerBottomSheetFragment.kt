package com.mw.churchattendance.ui.classroom

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.mw.churchattendance.R
import com.mw.churchattendance.base.BaseBottomSheetDialogFragment
import com.mw.churchattendance.data.repository.RoomResult
import com.mw.churchattendance.databinding.FragmentClassroomPickerBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Asks which room this phone is standing in.
 *
 * The answer is a property of the handset, not of the person signed into it, so it survives
 * sign-out and is never asked again until somebody changes it.
 */
@AndroidEntryPoint
class ClassroomPickerBottomSheetFragment : BaseBottomSheetDialogFragment() {

    private lateinit var binding: FragmentClassroomPickerBinding
    private val viewModel: ClassroomPickerViewModel by viewModels()

    private val adapter by lazy {
        ClassroomAdapter(
            onPicked = { name ->
                viewModel.select(name)
                dismiss()
            },
            onAddRoom = ::promptAddRoom,
            onManage = ::promptManageRoom
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = DataBindingUtil.inflate(
            inflater, R.layout.fragment_classroom_picker, container, false
        )

        binding.roomList.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@ClassroomPickerBottomSheetFragment.adapter
        }

        binding.tvHint.setText(R.string.room_long_press_hint)

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.rows.collect { adapter.submit(it) }
        }

        return binding.root
    }

    // ------------------------------------------------------------------- admin

    private fun promptAddRoom() {
        promptForName(getString(R.string.add_room), prefill = "") { name ->
            viewModel.addRoom(name) { report(it) { room, _ -> getString(R.string.room_added, room) } }
        }
    }

    /**
     * Rename or remove, chosen after the long-press.
     *
     * Both are rare and destructive enough to be worth a second tap. Rename in particular is not
     * an edit — the room's name is its document id, so it is a create, a fan-out across every
     * child in it, and a delete.
     */
    private fun promptManageRoom(room: String) {
        AlertDialog.Builder(requireContext())
            .setTitle(room)
            .setItems(
                arrayOf(getString(R.string.rename_room), getString(R.string.delete_room))
            ) { _, which ->
                if (which == 0) promptRenameRoom(room) else confirmDeleteRoom(room)
            }
            .show()
    }

    private fun promptRenameRoom(room: String) {
        promptForName(getString(R.string.rename_room), prefill = room) { name ->
            viewModel.renameRoom(room, name) {
                report(it) { renamed, moved -> getString(R.string.room_renamed, renamed, moved) }
            }
        }
    }

    private fun confirmDeleteRoom(room: String) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.delete_room)
            .setMessage(getString(R.string.delete_room_confirm, room))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                viewModel.deleteRoom(room) {
                    report(it) { name, moved -> getString(R.string.room_deleted, name, moved) }
                }
            }
            .show()
    }

    private fun promptForName(title: String, prefill: String, onName: (String) -> Unit) {
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setHint(R.string.room_name)
            setText(prefill)
            setSelection(prefill.length)
        }
        // Wrapped so the field is not flush against the dialog edges on every OEM skin.
        val container = FrameLayout(requireContext()).apply {
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }

        AlertDialog.Builder(requireContext())
            .setTitle(title)
            .setView(container)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                onName(input.text.toString().trim())
            }
            .show()
    }

    private fun report(result: RoomResult, success: (String, Int) -> String) {
        if (!isAdded) return
        val message = when (result) {
            is RoomResult.Failure -> result.message
            is RoomResult.Success -> success(result.room, result.childrenMoved)
        }
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }

    /**
     * Opens the sheet at full height on a transparent backdrop.
     *
     * Both halves matter. Without the transparent background the sheet paints its own
     * square-cornered surface over the rounded one in the layout, so the panel looks sliced off
     * at the top; without the expanded state it opens at the default half-height peek and the
     * room list is cut short on a tall, narrow cover screen.
     */
    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?: return

        sheet.setBackgroundResource(android.R.color.transparent)
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    companion object {
        const val TAG = "classroom_picker"
    }
}
