package com.mw.churchattendance.ui.promotions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PromotionsViewModel @Inject constructor(
    private val repository: TagRepository
) : ViewModel() {

    val pending: StateFlow<List<Child>> = repository.pendingPromotions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun apply(onDone: (Int) -> Unit) {
        viewModelScope.launch { onDone(repository.applyPromotions()) }
    }
}
