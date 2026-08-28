package com.mw.churchattendance.ui.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.BuildConfig
import com.mw.churchattendance.data.auth.AuthRepository
import com.mw.churchattendance.data.seed.DemoDataSeeder
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.SyncStatus
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: TagRepository,
    private val authRepository: AuthRepository,
    private val classrooms: ClassroomRepository,
    private val seeder: DemoDataSeeder
) : ViewModel() {

    /** Which room this handset is serving, or null for the front desk's "all rooms". */
    val selectedRoom: StateFlow<String?> = classrooms.selectedRoom

    /** Name of the signed-in staff member, for the header greeting. */
    val staffName: StateFlow<String?> = authRepository.staffName

    init {
        viewModelScope.launch {
            authRepository.refreshStaffName()

            // Seeding writes to Firestore, which the rules only allow for signed-in staff, so
            // it runs here rather than at startup. No-op once any device has seeded.
            if (BuildConfig.DEBUG) {
                runCatching { seeder.seedIfEmpty() }
                    .onFailure { Log.w("SEED", "seed skipped: ${it.message}") }
            }

            // Rooms are production data, not demo data, so this is not DEBUG-gated. It runs
            // after sign-in because the rules only let staff write.
            runCatching { classrooms.seedIfEmpty() }
                .onFailure { Log.w("SEED", "classroom seed skipped: ${it.message}") }
        }
    }

    fun signOut() = authRepository.signOut()

    /**
     * How many children are inside right now — in this phone's room, or the whole church when
     * it is set to "all rooms". A helper in the crèche counting the whole building would be
     * counting the wrong thing.
     */
    val checkedInCount: StateFlow<Int> =
        combine(repository.checkedInChildren, classrooms.selectedRoom) { inside, room ->
            if (room == null) inside.size else inside.count { it.childClass == room }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** How many tags are currently out with families. */
    val tagsOutCount: StateFlow<Int> = repository.activeAssignmentCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /**
     * Whether anything the desk has done is still sitting in the outbox.
     *
     * Home is where this belongs: it is the screen a helper comes back to between families, and
     * the only one they will be looking at when the signal drops.
     */
    val syncStatus: StateFlow<SyncStatus> = repository.syncStatus()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SyncStatus())

    fun dismissSyncError() = repository.clearSyncError()

    fun resolveTag(tagId: String, onResult: (TagResolution) -> Unit) {
        viewModelScope.launch { onResult(repository.resolveTag(tagId)) }
    }

    fun checkOutChildren(parentId: String, childIds: List<String>, onResult: (CheckOutResult) -> Unit) {
        viewModelScope.launch { onResult(repository.checkOutChildren(parentId, childIds)) }
    }

    fun returnTag(tagId: String, onResult: (CheckOutResult) -> Unit) {
        viewModelScope.launch { onResult(repository.returnTag(tagId)) }
    }
}
