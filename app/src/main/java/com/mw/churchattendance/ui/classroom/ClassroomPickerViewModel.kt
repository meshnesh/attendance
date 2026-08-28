package com.mw.churchattendance.ui.classroom

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
        val insideByRoom = inside.groupingBy { it.childClass }.eachCount()

        buildList {
            add(
                ClassroomRow(
                    name = null,
                    label = "All rooms",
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
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        // The collection is created on first use rather than by hand in the console, so the
        // picker is never empty on a fresh church. No-op once any device has seeded it.
        viewModelScope.launch { classrooms.seedIfEmpty() }
    }

    fun select(name: String?) = classrooms.selectRoom(name)
}
