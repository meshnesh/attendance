package com.mw.churchattendance.ui.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mw.churchattendance.data.auth.AuthRepository
import com.mw.churchattendance.data.model.Child
import com.mw.churchattendance.data.model.CheckOutResult
import com.mw.churchattendance.data.model.SyncStatus
import com.mw.churchattendance.data.model.TagResolution
import com.mw.churchattendance.data.repository.ClassroomRepository
import com.mw.churchattendance.data.repository.TagRepository
import com.mw.churchattendance.data.seed.DemoDataSeeder
import com.mw.churchattendance.data.seed.SeedResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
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

    /**
     * A revoked volunteer should lose the desk, not keep it until they think to sign out.
     *
     * The check is deliberately forgiving: `verifyStillStaff` treats an unreachable backend as
     * "still staff", because locking a helper out of a check-in queue over a dropped signal is
     * a far worse failure than letting a removed account run one more service.
     */
    private val _revoked = MutableStateFlow(false)
    val revoked: StateFlow<Boolean> = _revoked.asStateFlow()

    init {
        viewModelScope.launch {
            authRepository.refreshStaffName()

            if (authRepository.isConfigured && !authRepository.verifyStillStaff()) {
                authRepository.signOut()
                _revoked.value = true
                return@launch
            }

            // Rooms are production data, not demo data. Demo *families* used to be seeded here
            // too, guarded by a family count taken against the shared backend — which meant the
            // first sign-in on a real church project wrote fifty invented families into it. That
            // now lives behind an explicit debug action with an explicit undo.
            runCatching { classrooms.seedIfEmpty() }
                .onFailure { Log.w("SEED", "classroom seed skipped: ${it.message}") }

            // One-off per document, and safe to re-run: gives legacy children an explicit class
            // provenance before anything starts trusting the derived room. See
            // TagRepository.reconcileClassrooms.
            // Logged either way. A migration that silently does nothing looks exactly like one
            // that had nothing to do, and the first version of this shipped matching zero
            // documents — so "ran, touched N" is worth a line in the log.
            runCatching { repository.reconcileClassrooms() }
                .onSuccess { Log.i("SEED", "class reconcile: backfilled $it child(ren)") }
                .onFailure { Log.w("SEED", "class reconcile skipped: ${it.message}") }
        }
    }

    fun signOut() = authRepository.signOut()

    /** Children whose stored room has fallen behind their age — the promotions badge. */
    val pendingPromotions: StateFlow<List<Child>> = repository.pendingPromotions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * How many children are inside right now — in this phone's room, or the whole church when
     * it is set to "all rooms". A helper in the crèche counting the whole building would be
     * counting the wrong thing.
     */
    val checkedInCount: StateFlow<Int> =
        combine(repository.checkedInChildren, classrooms.selectedRoom) { inside, room ->
            if (room == null) inside.size else inside.count { it.room == room }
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

    fun checkOutChildren(
        parentId: String,
        childIds: List<String>,
        collectedByName: String? = null,
        onResult: (CheckOutResult) -> Unit
    ) {
        viewModelScope.launch {
            onResult(repository.checkOutChildren(parentId, childIds, collectedByName))
        }
    }

    fun returnTag(tagId: String, onResult: (CheckOutResult) -> Unit) {
        viewModelScope.launch { onResult(repository.returnTag(tagId)) }
    }

    // ------------------------------------------------------------- demo data

    /**
     * Reachable only from a debug build, and only on purpose. See [DemoDataSeeder] for why
     * this stopped running by itself.
     */
    fun seedDemo(onResult: (SeedResult) -> Unit) {
        viewModelScope.launch { onResult(seeder.seed()) }
    }

    fun wipeDemo(onResult: (SeedResult) -> Unit) {
        viewModelScope.launch { onResult(seeder.wipe()) }
    }
}
