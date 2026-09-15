package com.mw.churchattendance.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Registering a family, and — new — editing one that already exists.
 *
 * Everything on file used to be write-once: `registerFamily` was the only path into `parents`
 * and `children`, so a misspelled name or a wrong date of birth was permanent short of opening
 * the Firebase console. The repository could already rename a parent; nothing called it.
 *
 * Edits to an existing child are written the moment the editor closes rather than staged behind
 * the Save button. Writes are local-first and durable immediately, so staging would buy nothing
 * but the chance to lose half a family to a back press.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val repository: TagRepository,
    classrooms: ClassroomRepository
) : ViewModel() {

    private val _parentId = MutableStateFlow<String?>(null)

    private val _parent = MutableStateFlow<Parent?>(null)
    val parent: StateFlow<Parent?> = _parent.asStateFlow()

    /** The rooms a child may be pinned to, for the dropdown. */
    val rooms: StateFlow<List<String>> = classrooms.allClassrooms
        .map { list -> list.map { it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * This family's children, live.
     *
     * Sourced from the same whole-collection listener every other screen uses, so an edit made
     * here shows up without a refresh and without a second query.
     */
    val children: StateFlow<List<Child>> = _parentId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repository.allChildren.map { all -> all.filter { it.parentId == id } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isEditing: Boolean get() = _parentId.value != null

    fun load(parentId: String) {
        _parentId.value = parentId
        viewModelScope.launch { _parent.value = repository.getParent(parentId) }
    }

    fun registerFamily(parent: Parent, children: List<Child>, onDone: (String) -> Unit) {
        viewModelScope.launch { onDone(repository.registerFamily(parent, children)) }
    }

    /**
     * Saves the parent half and adds any newly staged children.
     *
     * The additions go through `addChildren`, not `registerFamily`: the latter writes the parent
     * document with a `set`, so reusing it here would replace the record `updateParent` had just
     * written one line earlier and drop the collector list on the floor.
     */
    fun saveEdits(
        parentId: String,
        name: String,
        phone: String,
        collectors: List<String>,
        collectionNotes: String,
        newChildren: List<Child>,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            repository.updateParent(parentId, name, phone, collectors, collectionNotes)
            repository.addChildren(parentId, newChildren)
            onDone()
        }
    }

    fun updateChild(
        childId: String,
        name: String,
        dob: Long,
        classOverride: String?,
        allergies: String,
        notes: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.updateChild(childId, name, dob, classOverride, allergies, notes)
            onDone()
        }
    }

    fun deleteChild(childId: String, onResult: (CheckOutResult) -> Unit) {
        viewModelScope.launch { onResult(repository.deleteChild(childId)) }
    }

    fun deleteFamily(parentId: String, onResult: (CheckOutResult) -> Unit) {
        viewModelScope.launch { onResult(repository.deleteFamily(parentId)) }
    }
}
