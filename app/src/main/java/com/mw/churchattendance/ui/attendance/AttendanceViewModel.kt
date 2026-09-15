package com.mw.churchattendance.ui.attendance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Attendance
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.report.AttendanceReport
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AttendanceViewModel @Inject constructor(
    private val repository: TagRepository,
    classrooms: ClassroomRepository
) : ViewModel() {

    /** Which room this phone is serving, so the register can say whose register it is. */
    val selectedRoom: StateFlow<String?> = classrooms.selectedRoom

    /**
     * Today's register, narrowed to this phone's room.
     *
     * The room helper wants the children in front of them, not the whole church. The front desk
     * leaves itself on "all rooms" and still sees everyone.
     */
    val todaysAttendance: StateFlow<List<Attendance>> =
        combine(repository.getTodaysAttendance(), classrooms.selectedRoom) { list, room ->
            if (room == null) list else list.filter { it.className == room }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ------------------------------------------------------------------ report

    /**
     * The window the report covers, as `yyyy-MM-dd` strings.
     *
     * Strings rather than dates because that is how `sessionDate` is stored, and comparing them
     * directly is what keeps the query to a single indexed field. Defaults to the last 30 days,
     * which is roughly four services — enough to see a trend without asking first.
     */
    private val _range = MutableStateFlow(daysAgo(30) to today())
    val range: StateFlow<Pair<String, String>> = _range.asStateFlow()

    /**
     * Rows in the window, narrowed to this phone's room.
     *
     * The room filter matches the register's: a crèche handset reporting the whole building
     * would answer a question nobody standing in the crèche asked.
     */
    val reportRows: StateFlow<List<Attendance>> = _range
        .flatMapLatest { (from, to) -> repository.getAttendanceBetween(from, to) }
        .combine(classrooms.selectedRoom) { rows, room ->
            if (room == null) rows else rows.filter { it.className == room }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val report: StateFlow<AttendanceReport> = reportRows
        .map(AttendanceReport::of)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AttendanceReport())

    fun setRange(from: String, to: String) {
        _range.value = from to to
    }

    fun setLastDays(days: Int) {
        _range.value = daysAgo(days) to today()
    }

    private fun today(): String = DATE_FORMAT.format(Date())

    private fun daysAgo(days: Int): String = DATE_FORMAT.format(
        Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -days) }.time
    )

    private companion object {
        val DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }

    /** Lets a class desk scan the family fob without walking back to the main screen. */
    fun resolveTag(tagId: String, onResult: (TagResolution) -> Unit) {
        viewModelScope.launch { onResult(repository.resolveTag(tagId)) }
    }

    fun getChild(childId: String, onResult: (Child?) -> Unit) {
        viewModelScope.launch { onResult(repository.getChild(childId)) }
    }

    fun getActiveWristband(childId: String, onResult: (String?) -> Unit) {
        viewModelScope.launch { onResult(repository.getActiveWristbandFor(childId)) }
    }
}
