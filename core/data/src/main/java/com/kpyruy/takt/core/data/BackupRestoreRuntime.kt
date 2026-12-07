package com.kpyruy.takt.core.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class BackupRestoreRuntime(initialStatus: BackupRestoreStatus) {
    val mutex = Mutex()
    private var generation = 0L
    private val readyGeneration = MutableStateFlow(generation.takeIf { initialStatus == BackupRestoreStatus.READY })
    private val mutableStatus = MutableStateFlow(initialStatus)
    val status = mutableStatus.asStateFlow()

    /** Called under the restore mutex, before mutation and after publishing the resolved stores. */
    fun setStatus(next: BackupRestoreStatus) {
        if (next != BackupRestoreStatus.READY && mutableStatus.value == BackupRestoreStatus.READY) generation++
        readyGeneration.value = generation.takeIf { next == BackupRestoreStatus.READY }
        mutableStatus.value = next
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun planningSnapshots(scope: CoroutineScope, observe: () -> Flow<PlanningSnapshot>): StateFlow<PlanningSnapshot?> {
        val snapshots = MutableStateFlow<PlanningSnapshot?>(null)
        scope.launch {
            readyGeneration.flatMapLatest { ready ->
                if (ready == null) emptyFlow() else observe().map { ready to it }
            }.collect { (candidateGeneration, snapshot) ->
                // A short restore can overtake a queued frame even if RESTORING was never observed.
                mutex.withLock {
                    if (candidateGeneration == readyGeneration.value) snapshots.value = snapshot
                }
            }
        }
        return snapshots.asStateFlow()
    }
}
