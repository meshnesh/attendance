package com.mw.churchattendance.ui.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.model.TagType
import com.mw.churchattendance.data.model.CheckInResult
import com.mw.churchattendance.data.model.CheckInSlot
import com.mw.churchattendance.data.model.ScanningTarget
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CheckInUiState(
    val parent: Parent? = null,
    val slots: List<CheckInSlot> = emptyList(),
    val fobId: String? = null,
    val awaiting: ScanningTarget? = null,
    val saving: Boolean = false,

    /**
     * Rooms this family has children in that this phone is not serving. Never silently
     * dropped — a desk that hides a child without saying so looks like a desk that has lost
     * one.
     */
    val roomsNotShown: List<String> = emptyList()
) {
    val readyToSubmit: Boolean
        get() = fobId != null && slots.any { it.present && !it.alreadyCheckedIn && it.wristbandId != null }
}

@HiltViewModel
class CheckInSessionViewModel @Inject constructor(
    private val repository: TagRepository,
    private val classrooms: ClassroomRepository
) : ViewModel() {

    private val _state = MutableStateFlow(CheckInUiState())
    val state: StateFlow<CheckInUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<CheckInEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<CheckInEvent> = _events.asSharedFlow()

    sealed class CheckInEvent {
        data class Message(val text: String) : CheckInEvent()
        data class Completed(val childrenCheckedIn: Int, val fobId: String) : CheckInEvent()
    }

    fun load(parentId: String) {
        viewModelScope.launch {
            val family = repository.getFamily(parentId) ?: run {
                _events.emit(CheckInEvent.Message("Family not found"))
                return@launch
            }
            // A phone set to a room hands out that room's wristbands and no others. The front
            // desk leaves itself on "all rooms" and checks the whole family in at once.
            val room = classrooms.selectedRoom.value
            val mine = family.children.filter { room == null || it.childClass == room }

            // A child who is already inside keeps whatever wristband they were handed earlier
            // today; we show it read-only rather than asking for a second one.
            val slots = mine.map { child ->
                CheckInSlot(
                    child = child,
                    present = !child.checkedIn,
                    wristbandId = if (child.checkedIn) {
                        repository.getActiveWristbandFor(child.childId)
                    } else null,
                    alreadyCheckedIn = child.checkedIn
                )
            }
            _state.value = CheckInUiState(
                parent = family.parent,
                slots = slots,
                fobId = repository.getActiveFobFor(parentId),
                roomsNotShown = (family.children - mine.toSet())
                    .map { it.childClass }
                    .distinct()
                    .sorted()
            )
        }
    }

    fun awaitFob() {
        _state.value = _state.value.copy(awaiting = ScanningTarget.Fob)
    }

    fun awaitWristband(childId: String) {
        _state.value = _state.value.copy(awaiting = ScanningTarget.Wristband(childId))
    }

    fun cancelScan() {
        _state.value = _state.value.copy(awaiting = null)
    }

    fun togglePresent(childId: String) {
        val slots = _state.value.slots.map { slot ->
            if (slot.child.childId != childId || slot.alreadyCheckedIn) slot
            else slot.copy(present = !slot.present, wristbandId = if (slot.present) null else slot.wristbandId)
        }
        _state.value = _state.value.copy(slots = slots)
    }

    /**
     * A scanned tag is accepted only if the pool says nobody else is holding it. That check is
     * what keeps a fob from silently following one family around.
     */
    fun onTagScanned(tagId: String) {
        val target = _state.value.awaiting ?: run {
            viewModelScope.launch {
                _events.emit(CheckInEvent.Message("Tap a fob or wristband slot before scanning"))
            }
            return
        }
        val parentId = _state.value.parent?.parentId ?: return

        viewModelScope.launch {
            when (val resolution = repository.resolveTag(tagId)) {
                is TagResolution.Available -> assign(target, tagId)
                is TagResolution.Fob ->
                    if (resolution.parent.parentId == parentId) assign(target, tagId)
                    else _events.emit(
                        CheckInEvent.Message("That fob is out with ${resolution.parent.name}. Return it first.")
                    )
                is TagResolution.Wristband ->
                    if (resolution.parent.parentId == parentId) assign(target, tagId)
                    else _events.emit(
                        CheckInEvent.Message("That wristband is on ${resolution.child.name}. Return it first.")
                    )
            }
        }
    }

    private suspend fun assign(target: ScanningTarget, tagId: String) {
        val current = _state.value
        when (target) {
            is ScanningTarget.Fob -> {
                if (current.slots.any { it.wristbandId == tagId }) {
                    _events.emit(CheckInEvent.Message("That tag is already a wristband in this check-in"))
                    return
                }
                _state.value = current.copy(fobId = tagId, awaiting = null)
                _events.emit(CheckInEvent.Message("Fob ${tagId.takeLast(6)} assigned to the family"))
            }

            is ScanningTarget.Wristband -> {
                if (current.fobId == tagId) {
                    _events.emit(CheckInEvent.Message("That tag is already this family's fob"))
                    return
                }
                if (current.slots.any { it.wristbandId == tagId && it.child.childId != target.childId }) {
                    _events.emit(CheckInEvent.Message("That wristband is already on another child here"))
                    return
                }
                val slots = current.slots.map { slot ->
                    if (slot.child.childId == target.childId) {
                        slot.copy(wristbandId = tagId, present = true)
                    } else slot
                }
                _state.value = current.copy(slots = slots, awaiting = null)
                val name = slots.first { it.child.childId == target.childId }.child.name
                _events.emit(CheckInEvent.Message("Wristband ${tagId.takeLast(6)} on $name"))
            }
        }
    }

    fun clearFob() {
        _state.value = _state.value.copy(fobId = null)
    }

    fun clearWristband(childId: String) {
        val slots = _state.value.slots.map {
            if (it.child.childId == childId) it.copy(wristbandId = null) else it
        }
        _state.value = _state.value.copy(slots = slots)
    }

    fun submit() {
        val current = _state.value
        val parentId = current.parent?.parentId ?: return
        val fobId = current.fobId ?: run {
            viewModelScope.launch { _events.emit(CheckInEvent.Message("Scan a fob for the parent")) }
            return
        }
        if (current.saving) return

        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            when (val result = repository.checkInFamily(parentId, fobId, current.slots)) {
                is CheckInResult.Success -> {
                    _state.value = _state.value.copy(saving = false)
                    _events.emit(CheckInEvent.Completed(result.childrenCheckedIn, result.fobId))
                }

                is CheckInResult.Failure -> {
                    _state.value = _state.value.copy(saving = false)
                    _events.emit(CheckInEvent.Message(result.message))
                }
            }
        }
    }

    val tagTypeForAwaiting: TagType?
        get() = when (_state.value.awaiting) {
            is ScanningTarget.Fob -> TagType.FOB
            is ScanningTarget.Wristband -> TagType.WRISTBAND
            null -> null
        }
}
