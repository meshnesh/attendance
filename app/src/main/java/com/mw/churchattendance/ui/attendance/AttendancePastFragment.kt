package com.mw.churchattendance.ui.attendance

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.mw.churchattendance.R
import com.mw.churchattendance.R.dimen
import com.mw.churchattendance.base.BaseFragment
import com.mw.churchattendance.data.report.AttendanceCsv
import com.mw.churchattendance.data.report.AttendanceReport
import com.mw.churchattendance.databinding.FragmentPastAttendanceBinding
import com.mw.churchattendance.util.recyclerview.GridSpacingItemDecoration
import com.mw.churchattendance.util.recyclerview.RecyclerViewClickListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * The register over a range of Sundays, with totals and a way off the phone.
 *
 * It used to be the last 500 rows with today's filtered out: no range, no totals, no export.
 * "How many children were in Disciples last month" had no answer, and the numbers could not be
 * got into a spreadsheet at all.
 */
@AndroidEntryPoint
class AttendancePastFragment : BaseFragment(), RecyclerViewClickListener {

    lateinit var binding: FragmentPastAttendanceBinding
    private val viewModel: AttendanceViewModel by viewModels()
    private val attendanceAdapter by lazy { AttendanceAdapter(this) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        super.onCreateView(inflater, container, savedInstanceState)
        binding = DataBindingUtil.inflate(
            inflater, R.layout.fragment_past_attendance, container, false
        )
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.attendanceList.apply {
            adapter = attendanceAdapter
            layoutManager = GridLayoutManager(requireContext(), 1)
            setHasFixedSize(true)
            addItemDecoration(
                GridSpacingItemDecoration(
                    requireContext(),
                    spanCount = 1,
                    spacing = dimen.keyline_4,
                    includeEdge = true,
                    headerNum = 0
                )
            )
        }

        binding.chip7.setOnClickListener { viewModel.setLastDays(7) }
        binding.chip30.setOnClickListener { viewModel.setLastDays(30) }
        binding.chip90.setOnClickListener { viewModel.setLastDays(90) }
        binding.tvRange.setOnClickListener { pickCustomRange() }
        binding.btnExport.setOnClickListener { export() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.range.collect { (from, to) ->
                        binding.tvRange.text = getString(R.string.date_range, from, to)
                    }
                }
                launch {
                    viewModel.reportRows.collect { rows ->
                        attendanceAdapter.updateAttendance(rows)
                        binding.tvEmpty.visibility =
                            if (rows.isEmpty()) View.VISIBLE else View.GONE
                        binding.btnExport.isEnabled = rows.isNotEmpty()
                    }
                }
                launch {
                    viewModel.report.collect(::renderReport)
                }
            }
        }
    }

    private fun renderReport(report: AttendanceReport) {
        binding.tvSummary.text = getString(
            R.string.report_summary, report.checkIns, report.distinctChildren, report.sessions
        )

        // The bulk-closed count is called out rather than folded into the totals: those children
        // were never handed to anybody, and a report that presents them as collected is the one
        // way this screen could actively mislead. Children still in the building are counted
        // separately — saying "not collected" about a child who is simply still in their room
        // would be an accusation the data does not support.
        val lines = buildList {
            report.byRoom.forEach {
                add("${it.room} · ${it.checkIns} check-ins · ${it.children} children")
            }
            if (report.stillInside > 0) {
                add(getString(R.string.still_inside) + " · ${report.stillInside}")
            }
            if (report.neverCollected > 0) {
                add(getString(R.string.never_collected) + " · ${report.neverCollected}")
            }
        }
        binding.tvBreakdown.text = lines.joinToString("\n")
    }

    /**
     * Writes the CSV to the cache and hands it to whatever the user picks to send it with.
     *
     * A share sheet rather than a save: the phone belongs to the church, the person who wants
     * the numbers is usually not holding it, and a file sitting in Downloads on the crèche
     * handset has not actually reached anybody.
     */
    private fun export() {
        val rows = viewModel.reportRows.value
        val (from, to) = viewModel.range.value

        try {
            val dir = File(requireContext().cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, AttendanceCsv.fileName(from, to))
            file.writeText(AttendanceCsv.build(rows))

            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                file
            )

            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.export_share_title))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, getString(R.string.export_share_title)))
        } catch (e: Exception) {
            Toast.makeText(
                requireContext(),
                getString(R.string.export_failed, e.message ?: e.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** Start date first, then end date, both bounded so the range cannot come out backwards. */
    private fun pickCustomRange() {
        val (from, _) = viewModel.range.value
        val start = Calendar.getInstance().apply {
            runCatching { DATE_FORMAT.parse(from) }.getOrNull()?.let { time = it }
        }

        DatePickerDialog(
            requireContext(),
            { _, year, month, day ->
                start.set(year, month, day)
                pickEndDate(start)
            },
            start.get(Calendar.YEAR),
            start.get(Calendar.MONTH),
            start.get(Calendar.DAY_OF_MONTH)
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
            setTitle(R.string.pick_start_date)
        }.show()
    }

    private fun pickEndDate(start: Calendar) {
        val end = Calendar.getInstance()

        DatePickerDialog(
            requireContext(),
            { _, year, month, day ->
                end.set(year, month, day)
                viewModel.setRange(DATE_FORMAT.format(start.time), DATE_FORMAT.format(end.time))
                // A hand-picked range is not any of the presets, so none of them should look
                // selected while it is showing.
                binding.rangeChips.clearCheck()
            },
            end.get(Calendar.YEAR),
            end.get(Calendar.MONTH),
            end.get(Calendar.DAY_OF_MONTH)
        ).apply {
            datePicker.minDate = start.timeInMillis
            datePicker.maxDate = System.currentTimeMillis()
            setTitle(R.string.pick_end_date)
        }.show()
    }

    override fun onClick(data: Any?) = Unit

    private companion object {
        val DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }
}
