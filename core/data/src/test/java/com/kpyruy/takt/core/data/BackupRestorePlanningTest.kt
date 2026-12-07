package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.AppSettings
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.CourseStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestorePlanningTest {
    @Test fun missedRestoringStatusStillRestartsAllSources() = runTest {
        val runtime = BackupRestoreRuntime(BackupRestoreStatus.READY)
        val before = frame("old", 5)
        val after = frame("restored", 3)
        val courses = MutableStateFlow(before.courses)
        var currentSettings = before.settings
        var subscriptions = 0
        val live = runtime.planningSnapshots(backgroundScope) {
            subscriptions++
            val settingsAtSubscription = currentSettings
            courses.map { before.copy(courses = it, settings = settingsAtSubscription) }
        }
        val published = mutableListOf<PlanningSnapshot>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            live.filterNotNull().collect { published += it }
        }
        runCurrent()
        assertEquals(listOf(before), published)

        runtime.mutex.withLock {
            runtime.setStatus(BackupRestoreStatus.RESTORING)
            courses.value = after.courses
            currentSettings = after.settings
            runtime.setStatus(BackupRestoreStatus.READY)
        }
        // The observing coroutine never ran while RESTORING was current.
        assertEquals(1, subscriptions)
        assertEquals(before, live.value)
        runCurrent()
        assertEquals(2, subscriptions)
        assertEquals(listOf(before, after), published)
    }

    @Test fun dropsOldCandidateWaitingToPublishAcrossTwoRestores() = runTest {
        val runtime = BackupRestoreRuntime(BackupRestoreStatus.READY)
        val before = frame("old", 5)
        val interim = frame("restored-first", 4)
        val after = frame("restored-second", 3)
        val candidate = MutableStateFlow(before)
        val computed = mutableListOf<PlanningSnapshot>()
        val live = runtime.planningSnapshots(backgroundScope) {
            candidate.map { value -> computed += value; value }
        }
        val published = mutableListOf<PlanningSnapshot>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            live.filterNotNull().collect { published += it }
        }
        runCurrent()

        runtime.mutex.withLock {
            // Queue an old-generation candidate before any restore signal can cancel its producer.
            val mixed = interim.copy(settings = before.settings)
            candidate.value = mixed
            runCurrent()
            assertEquals(mixed, computed.last())
            assertEquals(listOf(before), published)
            runtime.setStatus(BackupRestoreStatus.RESTORING)
            candidate.value = interim
            runtime.setStatus(BackupRestoreStatus.READY)
            runtime.setStatus(BackupRestoreStatus.RESTORING)
            candidate.value = after
            runtime.setStatus(BackupRestoreStatus.READY)
        }
        runCurrent()
        assertEquals(listOf(before, after), published)
        assertEquals(after, live.value)
    }

    @Test fun pendingRecoveryRetainsLastFullFrameAndWaitsForFreshSubscription() = runTest {
        val runtime = BackupRestoreRuntime(BackupRestoreStatus.RECOVERY_REQUIRED)
        val before = frame("recovered", 3)
        val after = frame("restored", 4)
        val sources = MutableStateFlow(before)
        val live = runtime.planningSnapshots(backgroundScope) { sources }
        runCurrent()
        assertNull(live.value)
        runtime.mutex.withLock { runtime.setStatus(BackupRestoreStatus.READY) }
        runCurrent()
        assertEquals(before, live.value)

        runtime.mutex.withLock {
            runtime.setStatus(BackupRestoreStatus.RESTORING)
            sources.value = after.copy(settings = before.settings)
            runtime.setStatus(BackupRestoreStatus.RECOVERY_REQUIRED)
        }
        runCurrent()
        assertEquals(before, live.value)
        runtime.mutex.withLock {
            sources.value = after
            runtime.setStatus(BackupRestoreStatus.READY)
        }
        runCurrent()
        assertEquals(after, live.value)
    }

    private fun frame(courseId: String, semester: Int) = PlanningSnapshot(
        courses = listOf(Course(courseId, "MAT", "Algebra", 5, semester, CourseStatus.ENROLLED)),
        absences = emptyList(),
        rules = emptyList(),
        oneOffEvents = emptyList(),
        exceptions = emptyList(),
        tasks = emptyList(),
        assessments = emptyList(),
        settings = AppSettings(currentSemester = semester),
    )
}
