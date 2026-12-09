package com.kpyruy.takt.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.kpyruy.takt.core.data.UisAutoExamPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class UisAutoExamAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as TaktApplication
        if (intent.action != ACTION_CHECK) {
            rearm(context, app.dataContainer.universityAccountRepository.autoExamPlans.value)
            return
        }
        val plans = app.dataContainer.universityAccountRepository.autoExamPlans.value
        if (plans.none { it.nextCheckMillis <= System.currentTimeMillis() }) {
            rearm(context, plans)
            return
        }
        if (!UisAutoExamJob.enqueue(context, intent.getBooleanExtra(EXACT, false))) {
            rearm(context, plans, minimumDelayMillis = 60_000L)
        }
    }

    companion object {
        private const val ACTION_CHECK = "com.kpyruy.takt.AUTO_EXAM_CHECK"
        private const val EXACT = "exactOpening"

        @android.annotation.SuppressLint("ScheduleExactAlarm") // Capability is checked immediately before scheduling.
        fun rearm(context: Context, plans: List<UisAutoExamPlan>, minimumDelayMillis: Long = 1_000L) {
            val alarm = context.getSystemService(AlarmManager::class.java)
            val next = plans.minOfOrNull { it.nextCheckMillis }
            val exact = next != null && plans.any { it.nextCheckMillis == next && it.opensAt.toEpochMilli() == next }
            val intent = Intent(context, UisAutoExamAlarm::class.java).setAction(ACTION_CHECK).putExtra(EXACT, exact)
            val token = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            if (next == null) {
                alarm.cancel(token)
                return
            }
            val whenMillis = maxOf(next, System.currentTimeMillis() + minimumDelayMillis)
            if (exact && (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms())) {
                try {
                    alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMillis, token)
                    return
                } catch (_: SecurityException) {
                    // The permission can be revoked while the plan is armed.
                }
            }
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMillis, token)
        }
    }
}

class UisAutoExamJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = CoroutineScope(Dispatchers.Main).launch {
            val app = application as TaktApplication
            try {
                withTimeoutOrNull(120_000L) { app.checkAutoExams() }
            } finally {
                if (isActive) {
                    val remaining = app.dataContainer.universityAccountRepository.autoExamPlans.value
                    val overdue = remaining.any { it.nextCheckMillis <= System.currentTimeMillis() }
                    UisAutoExamAlarm.rearm(app, remaining, minimumDelayMillis = if (overdue) 60_000L else 1_000L)
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    override fun onDestroy() {
        running?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 0x455841

        fun enqueue(context: Context, opening: Boolean): Boolean {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return true
            val component = ComponentName(context, UisAutoExamJob::class.java)
            if (opening && Build.VERSION.SDK_INT >= 31) {
                val expedited = JobInfo.Builder(JOB_ID, component).setExpedited(true).build()
                if (scheduler.schedule(expedited) == JobScheduler.RESULT_SUCCESS) return true
            }
            val job = JobInfo.Builder(JOB_ID, component).setOverrideDeadline(0).build()
            return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
        }
    }
}
