package com.kpyruy.takt.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.util.Log
import com.kpyruy.takt.core.data.UisAutoExamPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class UisAutoExamJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        activeJobId = params.jobId
        val app = application as TaktApplication
        running = CoroutineScope(Dispatchers.Main).launch {
            try {
                withTimeoutOrNull(120_000L) { app.checkAutoExams() }
            } finally {
                if (isActive) {
                    val remaining = app.dataContainer.universityAccountRepository.autoExamPlans.value
                    val scheduled = scheduleNext(app, remaining, finishingJobId = params.jobId)
                    jobFinished(params, !scheduled)
                    activeJobId = null
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (activeJobId == params.jobId) {
            activeJobId = null
            running?.cancel()
        }
        return true
    }

    override fun onDestroy() {
        activeJobId = null
        running?.cancel()
        super.onDestroy()
    }

    companion object {
        private val jobIds = listOf(0x455841, 0x455842)
        private const val NEXT_CHECK = "nextCheckMillis"
        private var activeJobId: Int? = null
        private var preferredJobId = jobIds.first()

        // The application, receiver and JobService all reschedule on the main thread.
        fun rearm(context: Context, plans: List<UisAutoExamPlan>, clockChanged: Boolean = false) {
            if (activeJobId == null && !scheduleNext(context, plans, clockChanged)) {
                Log.w("UisAutoExamJob", "Android could not schedule the next exam check")
            }
        }

        private fun scheduleNext(
            context: Context,
            plans: List<UisAutoExamPlan>,
            clockChanged: Boolean = false,
            finishingJobId: Int? = null,
        ): Boolean {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            // Replacing a running job stops it. Finish the current slot after scheduling the other one.
            val available = jobIds.filterNot { it == finishingJobId }.sortedBy { it != preferredJobId }
            val next = plans.minOfOrNull { it.nextCheckMillis }
            if (next == null) {
                available.forEach(scheduler::cancel)
                return true
            }
            val current = available.firstNotNullOfOrNull(scheduler::getPendingJob)
            val jobId = current?.id ?: available.first()
            if (!clockChanged && current?.extras?.getLong(NEXT_CHECK) == next) {
                preferredJobId = jobId
                return true
            }
            val now = System.currentTimeMillis()
            val delay = if (finishingJobId != null && next <= now) 60_000L else maxOf(1_000L, next - now)
            val job = JobInfo.Builder(jobId, ComponentName(context, UisAutoExamJob::class.java))
                .setMinimumLatency(delay)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setExtras(PersistableBundle().apply { putLong(NEXT_CHECK, next) })
                .build()
            val scheduled = scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
            if (scheduled) preferredJobId = jobId
            return scheduled
        }
    }
}

class UisAutoExamReschedule : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED && intent.action != Intent.ACTION_TIME_CHANGED) return
        val app = context.applicationContext as TaktApplication
        UisAutoExamJob.rearm(context, app.dataContainer.universityAccountRepository.autoExamPlans.value, clockChanged = true)
    }
}
