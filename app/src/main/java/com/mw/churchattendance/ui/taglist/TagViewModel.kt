package com.mw.churchattendance.ui.taglist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.Parent
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.TagPoolItem
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The tag pool: the church's shelf of wristbands and fobs, and who currently has each one.
 */
@HiltViewModel
class TagViewModel @Inject constructor(
    private val repository: TagRepository
) : ViewModel() {

    val pool: StateFlow<List<TagPoolItem>> = repository.tagPool
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val outCount: StateFlow<Int> = repository.tagPool
        .map { items -> items.count { !it.isAvailable } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val availableCount: StateFlow<Int> = repository.tagPool
        .map { items -> items.count { it.isAvailable } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun returnTag(tagId: String, onResult: (CheckOutResult) -> Unit) {
        viewModelScope.launch { onResult(repository.returnTag(tagId)) }
    }

    /** End of day sweep — every tag still out comes back to the shelf. */
    fun releaseAll(onResult: (Int) -> Unit) {
        viewModelScope.launch { onResult(repository.releaseAllTags()) }
    }

    /**
     * Who the sweep is about to mark as not collected.
     *
     * Asked before the confirmation rather than reported after it: "return every tag" sounds
     * like tidying a shelf, and the fact that it also closes live attendance records for
     * children nobody came for is exactly what the person tapping it needs to see first.
     */
    fun stillInside(onResult: (List<Child>) -> Unit) {
        viewModelScope.launch { onResult(repository.stillInside()) }
    }

    fun registerFamily(parent: Parent, children: List<Child>, onResult: (String) -> Unit) {
        viewModelScope.launch { onResult(repository.registerFamily(parent, children)) }
    }
}
