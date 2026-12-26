package com.kpyruy.takt.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kpyruy.takt.core.data.TaktDataContainer
import com.kpyruy.takt.core.data.AppReleaseRepository
import com.kpyruy.takt.core.data.GitHubReleaseClient
import com.kpyruy.takt.core.data.SharedPreferencesAppReleaseStore
import com.kpyruy.takt.core.data.AndroidReminderNotificationDelivery
import com.kpyruy.takt.core.data.ReminderCoordinatorOwner
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.data.uis.UisBackgroundState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TaktApplication : Application(), ReminderCoordinatorOwner {
    override val reminderCoordinator get() = dataContainer.reminderCoordinator
    /** Survives activity recreation, but is reset when Android starts a new process. */
    var deviceUnlocked by mutableStateOf(false)

    lateinit var dataContainer: TaktDataContainer
        private set

    lateinit var appReleaseRepository: AppReleaseRepository
        private set

    override fun onCreate() {
        super.onCreate()
        dataContainer = TaktDataContainer(this)
        reminderCoordinator.start(AndroidReminderNotificationDelivery(this, AppReminderTextProvider))
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: android.app.Activity) { reminderCoordinator.requestRefresh() }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
        val installed = packageManager.getPackageInfo(packageName, 0)
        val releaseClient = GitHubReleaseClient.forPublicReleases()
        appReleaseRepository = AppReleaseRepository(installed.versionName.orEmpty(),
            SharedPreferencesAppReleaseStore(this), releaseClient::latest,
            isUpdate = installed.lastUpdateTime > installed.firstInstallTime)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            dataContainer.documentStore.startAutoSync(this)
        }
        scope.launch {
            val account = dataContainer.universityAccountRepository
            combine(account.hasAccount, account.session.state, account.backgroundState) { saved, state, background ->
                val keepAlive = saved && background != UisBackgroundState.OFF
                (saved && state == UisResult.CONNECTED || keepAlive) to keepAlive
            }.distinctUntilChanged().collect { (enabled, keepAlive) ->
                UisChangeCheckService.schedule(this@TaktApplication, enabled, keepAlive)
            }
        }
        scope.launch(Dispatchers.Main) {
            dataContainer.universityAccountRepository.autoExamPlans.collect { UisAutoExamJob.rearm(this@TaktApplication, it) }
        }
        scope.launch {
            dataContainer.universityAccountRepository.session.state.collect {
                if (it == UisResult.CONNECTED) checkAutoExams(resumedSession = true)
            }
        }
    }

    suspend fun checkAutoExams(resumedSession: Boolean = false) = withContext(Dispatchers.IO) {
        try {
            dataContainer.universityAccountRepository.checkAutoExams(resumedSession) { id, courseCode, message ->
                UisChangeCheckService.notifyAutoExam(this@TaktApplication,
                    dataContainer.settingsRepository.settings.value.language, id, courseCode, message)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The kept plan provides the retry point after a storage or scheduling failure.
        }
    }

    suspend fun checkUisChanges(periodic: Boolean = false) = withContext(Dispatchers.IO) {
        try {
            val account = dataContainer.universityAccountRepository
            if (account.autoExamPlans.value.any { it.nextCheckMillis <= System.currentTimeMillis() }) checkAutoExams()
            account.checkStudyChanges(periodic, onSignInRequired = {
                UisChangeCheckService.notifySignIn(this@TaktApplication, dataContainer.settingsRepository.settings.value.language)
            }) {
                UisChangeCheckService.notifyChanges(this@TaktApplication, dataContainer.settingsRepository.settings.value.language)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A network or session failure is retried by the next regular check.
        }
    }
}
