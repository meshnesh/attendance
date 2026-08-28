package com.mw.churchattendance.ui.attendance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Attendance
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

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

    val pastAttendance: StateFlow<List<Attendance>> =
        repository.getPastAttendance()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
