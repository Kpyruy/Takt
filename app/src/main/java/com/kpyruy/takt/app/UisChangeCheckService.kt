package com.kpyruy.takt.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.kpyruy.takt.core.data.AndroidReminderPermissions
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class UisChangeCheckService : JobService() {
    private var check: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        check = CoroutineScope(Dispatchers.Main).launch {
            try {
                withTimeoutOrNull(45_000L) { (application as TaktApplication).checkUisChanges(periodic = true) }
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        check?.cancel()
        return false
    }

    override fun onDestroy() {
        check?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 0x554953
        internal const val CHANNEL_ID = "takt_uis_updates_v1"

        fun schedule(context: Context, enabled: Boolean, keepAlive: Boolean = false) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!enabled) {
                scheduler.cancel(JOB_ID)
                return
            }
            val interval = if (keepAlive) 15 * 60_000L else 30 * 60_000L
            val pending = scheduler.getPendingJob(JOB_ID)
            if (pending?.intervalMillis == interval && pending.isPersisted == keepAlive) return
            scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, UisChangeCheckService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(keepAlive)
                .setPeriodic(interval)
                .build())
        }

        fun notifySignIn(context: Context, language: AppLanguage): Boolean {
            val channel = TaktI18n.text(UiKey.UIS_CHANGES_CHANNEL, language)
            return post(context, channel, channel, TaktI18n.text(UiKey.UIS_BACKGROUND_SIGN_IN, language),
                tag = "auto-exam:signin")
        }

        @android.annotation.SuppressLint("MissingPermission") // Android can revoke permission between check and delivery.
        fun notifyChanges(context: Context, language: AppLanguage) {
            val title = TaktI18n.text(UiKey.UIS_CHANGES_CHANNEL, language)
            post(context, title, title, TaktI18n.text(UiKey.UIS_CHANGES_NOTIFICATION, language), tag = null)
        }

        fun notifyAutoExam(context: Context, language: AppLanguage, id: String, courseCode: String, message: String): Boolean {
            val channel = TaktI18n.text(UiKey.UIS_CHANGES_CHANNEL, language)
            val title = if (id == "signin") TaktI18n.text(UiKey.UIS_AUTO_EXAM_TITLE, language) else courseCode
            return post(context, channel, title, TaktI18n.text(message, language), tag = "auto-exam:$id")
        }

        @android.annotation.SuppressLint("MissingPermission")
        private fun post(context: Context, channel: String, title: String, body: String, tag: String?): Boolean {
            if (!AndroidReminderPermissions.read(context).notificationsAllowed) return false
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, channel, NotificationManager.IMPORTANCE_DEFAULT))
            if (manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) return false
            val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val target = PendingIntent.getActivity(context, JOB_ID, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.kpyruy.takt.core.data.R.drawable.takt_reminder_small)
                .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(target).setAutoCancel(true)
                .build()
            return try { manager.notify(tag, JOB_ID, notification); true } catch (_: SecurityException) { false }
        }
    }
}
