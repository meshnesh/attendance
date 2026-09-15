package com.mw.churchattendance.ui.classroom

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.RoomResult
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ClassroomPickerViewModel @Inject constructor(
    private val classrooms: ClassroomRepository,
    tagRepository: TagRepository
) : ViewModel() {

    /**
     * The rooms, each with a live count of who is inside it right now.
     *
     * The counts are the point of showing this list at all: a helper picking a room wants to
     * confirm they have landed on the one with their children in it.
     */
    val rows: StateFlow<List<ClassroomRow>> = combine(
        classrooms.allClassrooms,
        tagRepository.checkedInChildren,
        classrooms.selectedRoom
    ) { rooms, inside, selected ->
        val insideByRoom = inside.groupingBy { it.room }.eachCount()

        buildList {
            add(
                ClassroomRow(
                    name = null,
                    label = "",
                    childrenInside = inside.size,
                    selected = selected == null
                )
            )
            rooms.forEach { room ->
                add(
                    ClassroomRow(
                        name = room.name,
                        label = room.name,
                        childrenInside = insideByRoom[room.name] ?: 0,
                        selected = selected == room.name
                    )
                )
            }
            // Label left blank: the ViewModel has no Context, and the adapter resolves the
            // string for both this row and "All rooms" rather than smuggling resources in here.
            add(
                ClassroomRow(
                    name = null,
                    label = "",
                    childrenInside = 0,
                    selected = false,
                    isAddRow = true
                )
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        // The collection is created on first use rather than by hand in the console, so the
        // picker is never empty on a fresh church. No-op once any device has seeded it.
        viewModelScope.launch { classrooms.seedIfEmpty() }
    }

    fun select(name: String?) = classrooms.selectRoom(name)

    fun addRoom(name: String, onResult: (RoomResult) -> Unit) {
        viewModelScope.launch { onResult(classrooms.addRoom(name)) }
    }

    fun renameRoom(from: String, to: String, onResult: (RoomResult) -> Unit) {
        viewModelScope.launch { onResult(classrooms.renameRoom(from, to)) }
    }

    fun deleteRoom(name: String, onResult: (RoomResult) -> Unit) {
        viewModelScope.launch { onResult(classrooms.deleteRoom(name)) }
    }
}
