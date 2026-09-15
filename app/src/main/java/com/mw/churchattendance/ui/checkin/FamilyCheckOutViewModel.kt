package com.mw.churchattendance.ui.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FamilyCheckOutViewModel @Inject constructor(
    private val repository: TagRepository,
    private val classrooms: ClassroomRepository
) : ViewModel() {

    private val _rows = MutableStateFlow<List<CheckOutRow>>(emptyList())
    val rows: StateFlow<List<CheckOutRow>> = _rows.asStateFlow()

    private val _elsewhere = MutableStateFlow<List<String>>(emptyList())

    private val _parent = MutableStateFlow<Parent?>(null)

    /** The family record, for the authorised-collector list and any collection notes. */
    val parent: StateFlow<Parent?> = _parent.asStateFlow()

    /**
     * Rooms this family still has children in, other than the one this phone is serving.
     *
     * Shown rather than silently dropped: a helper who sees one child on a fob scan needs to
     * know the other two are down the corridor, not that they have already gone home.
     */
    val childrenInOtherRooms: StateFlow<List<String>> = _elsewhere.asStateFlow()

    fun load(parentId: String, restrictToChildId: String?) {
        viewModelScope.launch {
            _parent.value = repository.getParent(parentId)
            val inside = repository.getChildrenOfParent(parentId).filter { it.checkedIn }

            // A wristband scan names one child and the helper is holding their band, so it is
            // never ambiguous — honour it whatever room this phone is set to. A fob scan is the
            // ambiguous one: it offers up the whole family, and that is where a phone in Saints
            // A must not be able to release a child still sitting in Disciples.
            val room = classrooms.selectedRoom.value
            val candidates = when {
                restrictToChildId != null -> inside.filter { it.childId == restrictToChildId }
                room == null -> inside
                else -> inside.filter { it.room == room }
            }

            _elsewhere.value = (inside - candidates.toSet())
                .map { it.room }
                .distinct()
                .sorted()

            // Parents collect one child at a time, walking class to class. Pre-ticking everyone
            // would make it far too easy to release a child who is still in their room, so
            // nothing is ticked unless there is only one child it could possibly be.
            val preselect = candidates.size == 1

            _rows.value = candidates.map { child ->
                CheckOutRow(
                    child = child,
                    wristbandId = repository.getActiveWristbandFor(child.childId),
                    selected = preselect
                )
            }
        }
    }

    fun toggle(childId: String) {
        _rows.value = _rows.value.map {
            if (it.child.childId == childId) it.copy(selected = !it.selected) else it
        }
    }

    fun selectedChildIds(): List<String> =
        _rows.value.filter { it.selected }.map { it.child.childId }

    fun selectedNames(): List<String> =
        _rows.value.filter { it.selected }.map { it.child.name }

    fun checkOut(
        parentId: String,
        childIds: List<String>,
        collectedByName: String?,
        onResult: (CheckOutResult) -> Unit
    ) {
        viewModelScope.launch {
            onResult(repository.checkOutChildren(parentId, childIds, collectedByName))
        }
    }

    /**
     * True when a name was typed that is neither the registered parent nor on their list.
     *
     * Not a block — the list is free text a volunteer filled in, and refusing a legitimate
     * grandmother because of a spelling would be worse than useless at a busy door. It raises
     * the question, and the desk answers it.
     */
    fun isUnexpectedCollector(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return false

        val known = buildList {
            _parent.value?.name?.let(::add)
            _parent.value?.authorisedCollectors?.let(::addAll)
        }
        if (known.isEmpty()) return false

        return known.none { it.trim().equals(trimmed, ignoreCase = true) }
    }
}
