package com.kpyruy.takt.core.data

import android.content.SharedPreferences
import com.kpyruy.takt.core.data.uis.UisResult
import com.kpyruy.takt.core.data.uis.UisSession
import com.kpyruy.takt.core.model.UiKey
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val uisZone = ZoneId.of("Europe/Bratislava")
private val day = Duration.ofDays(1)
private val hour = Duration.ofHours(1)

@Serializable
data class UisAutoExamPlan(
    val courseId: String,
    val term: UisExamTerm,
    val nextCheckMillis: Long,
    val needsSignIn: Boolean = false,
    val signInNotified: Boolean = false,
    val submitted: Boolean = false,
) {
    val opensAt: Instant get() = requireNotNull(term.registrationOpens).atZone(uisZone).toInstant()
    internal val startsAt: Instant get() = term.start.atZone(uisZone).toInstant()
}

internal fun nextAutoExamCheck(now: Instant, opens: Instant): Instant {
    val finalDay = opens.minus(day)
    return if (now < finalDay) minOf(now.plus(day), finalDay)
    else minOf(now.plus(hour), opens)
}

/** Access is serialized with the account's manual registration and account changes. */
internal class UisAutoExamRegistration(
    private val preferences: SharedPreferences,
    private val session: UisSession,
    private val exams: UisExamRepository,
    hasAccount: Boolean,
    private val clock: () -> Instant = Instant::now,
) {
    private val pending = MutableStateFlow(if (hasAccount) readPlans() else emptyList())
    val plans = pending.asStateFlow()

    suspend fun schedule(courseId: String, term: UisExamTerm) {
        val now = clock()
        val opening = requireNotNull(term.registrationOpens).atZone(uisZone).toInstant()
        require(!term.registered && !term.conflictsWithRegistration && term.isExam &&
            opening > now && opening < term.start.atZone(uisZone).toInstant())
        check(pending.value.none { it.courseId == courseId })
        save(pending.value + UisAutoExamPlan(courseId, term, nextAutoExamCheck(now, opening).toEpochMilli()))
    }

    suspend fun cancel(termId: String) {
        val kept = pending.value.filterNot { it.term.id == termId }
        if (kept != pending.value) save(kept)
    }

    fun clearFrom(editor: SharedPreferences.Editor): SharedPreferences.Editor = editor.remove(KEY)

    fun clearMemory() { pending.value = emptyList() }

    suspend fun check(resumedSession: Boolean, canResume: Boolean, notify: (String, String, String) -> Boolean) {
        val now = clock()
        val connected = session.state.value == UisResult.CONNECTED
        val due = pending.value.filter {
            it.nextCheckMillis <= now.toEpochMilli() || (resumedSession && connected && it.needsSignIn)
        }
        if (due.isEmpty()) return
        val active = due.filter { now < it.startsAt }
        for (plan in due - active.toSet()) finish(plan, UiKey.UIS_AUTO_EXAM_MISSED, notify)
        if (active.isEmpty()) return
        if (!connected) {
            if (canResume) retryChecks(active, now) else postponeForSignIn(active, now, notify)
            return
        }

        val terms = try {
            exams.refreshRegistrations()
        } catch (_: TeachingAuthenticationRequired) {
            postponeForSignIn(active, now, notify)
            return
        } catch (_: TeachingSessionUnavailable) {
            postponeForSignIn(active, now, notify)
            return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            retryChecks(active, now)
            return
        }
        for (plan in active) {
            val current = terms.singleOrNull { it.sameSittingAs(plan.term) && it.courseCode == plan.term.courseCode }
            val opening = current?.registrationOpens?.atZone(uisZone)?.toInstant()
                ?: plan.opensAt.takeIf { current?.canRegister == true }
            when {
                current?.registered == true -> finish(plan, UiKey.UIS_AUTO_EXAM_SUCCESS, notify)
                plan.submitted -> finish(plan, UiKey.UIS_EXAM_NOT_CONFIRMED, notify)
                current == null || opening == null || opening >= plan.startsAt ->
                    finish(plan, UiKey.UIS_EXAM_TERM_CHANGED, notify)
                clock() < opening -> replace(plan, plan.copy(term = current.withAutoOpening(plan.term),
                    needsSignIn = false, signInNotified = false,
                    nextCheckMillis = nextAutoExamCheck(clock(), opening).toEpochMilli()))
                clock() >= plan.startsAt -> finish(plan, UiKey.UIS_AUTO_EXAM_MISSED, notify)
                !current.canRegister -> finish(plan, UiKey.UIS_EXAM_ACTION_UNAVAILABLE, notify)
                else -> submit(plan, current, notify)
            }
        }
    }

    private suspend fun submit(plan: UisAutoExamPlan, current: UisExamTerm, notify: (String, String, String) -> Boolean) {
        var attempt = plan
        val update = try {
            exams.submitAutoRegistration(current) {
                // Preflight reads may need sign-in. Only an imminent write needs the durable replay guard.
                val submitted = retry(plan.copy(term = current.withAutoOpening(plan.term), submitted = true,
                    needsSignIn = false, signInNotified = false), clock())
                persist(pending.value.map { if (it == plan) submitted else it })
                attempt = submitted
            }
        } catch (_: TeachingAuthenticationRequired) {
            postponeForSignIn(listOf(attempt), clock(), notify)
            return
        } catch (_: TeachingSessionUnavailable) {
            postponeForSignIn(listOf(attempt), clock(), notify)
            return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (!attempt.submitted) replace(plan, retry(plan, clock()))
            return
        }
        finish(attempt, when (update.outcome) {
            UisExamRegistrationOutcome.CONFIRMED -> UiKey.UIS_AUTO_EXAM_SUCCESS
            UisExamRegistrationOutcome.TERM_CHANGED -> UiKey.UIS_EXAM_TERM_CHANGED
            UisExamRegistrationOutcome.ACTION_UNAVAILABLE -> UiKey.UIS_EXAM_ACTION_UNAVAILABLE
            UisExamRegistrationOutcome.NOT_CONFIRMED -> when (update.refusal) {
                UisExamRefusal.FULL -> UiKey.UIS_EXAM_REFUSAL_FULL
                UisExamRefusal.WINDOW_CLOSED -> UiKey.UIS_EXAM_REFUSAL_WINDOW
                UisExamRefusal.NOT_ELIGIBLE -> UiKey.UIS_EXAM_REFUSAL_ELIGIBILITY
                UisExamRefusal.REFUSED -> UiKey.UIS_EXAM_REFUSED
                null -> UiKey.UIS_EXAM_NOT_CONFIRMED
            }
        }, notify)
    }

    private suspend fun postponeForSignIn(due: List<UisAutoExamPlan>, now: Instant, notify: (String, String, String) -> Boolean) {
        val alreadyWarned = pending.value.any { it.signInNotified }
        val notice = due.first()
        val warned = alreadyWarned || notify("signin", notice.term.courseCode, UiKey.UIS_AUTO_EXAM_SIGN_IN)
        save(pending.value.map { plan ->
            if (plan !in due) plan else plan.copy(needsSignIn = true, signInNotified = warned,
                nextCheckMillis = minOf(plan.startsAt, if (now < plan.opensAt) nextAutoExamCheck(now, plan.opensAt)
                    else now.plus(hour)).toEpochMilli())
        })
    }

    private suspend fun retryChecks(active: List<UisAutoExamPlan>, now: Instant) {
        save(pending.value.map { if (it in active) retry(it, now) else it })
    }

    private fun retry(plan: UisAutoExamPlan, now: Instant): UisAutoExamPlan {
        val next = if (now < plan.opensAt) nextAutoExamCheck(now, plan.opensAt) else now.plus(Duration.ofMinutes(15))
        return plan.copy(nextCheckMillis = minOf(plan.startsAt, next).toEpochMilli())
    }

    private suspend fun finish(plan: UisAutoExamPlan, message: String, notify: (String, String, String) -> Boolean) {
        cancel(plan.term.id)
        notify(plan.term.id, plan.term.courseCode, message)
    }

    private suspend fun replace(previous: UisAutoExamPlan, plan: UisAutoExamPlan) =
        save(pending.value.map { if (it == previous) plan else it })

    private suspend fun save(plans: List<UisAutoExamPlan>) = withContext(Dispatchers.IO) {
        persist(plans)
    }

    private fun persist(plans: List<UisAutoExamPlan>) {
        check(preferences.edit().putString(KEY, Json.encodeToString(plans)).commit())
        pending.value = plans
    }

    private fun readPlans(): List<UisAutoExamPlan> = runCatching {
        Json.decodeFromString<List<UisAutoExamPlan>>(preferences.getString(KEY, "[]") ?: "[]").filter {
            it.term.registrationOpens != null
        }
    }.getOrDefault(emptyList())

    private companion object { const val KEY = "uis_auto_exam_registration" }
}
