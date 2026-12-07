package com.kpyruy.takt.feature.settings

import androidx.compose.runtime.Composable
import com.kpyruy.takt.core.data.BackupCourse
import com.kpyruy.takt.core.data.BackupExamInfo
import com.kpyruy.takt.core.data.BackupGradeItem
import com.kpyruy.takt.core.data.BackupGradeScale
import com.kpyruy.takt.core.data.BackupProgressChanges
import com.kpyruy.takt.core.data.BackupStudyTask
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.i18n.t
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun BackupProgressDetails(changes: BackupProgressChanges, courses: List<BackupCourse>) {
    val codes = courses.associate { it.id to it.code }
    changes.courses.forEach { (before, after) ->
        val code = after?.code ?: before?.code.orEmpty()
        BackupSettingChange(code, before.resultLabel(), after.resultLabel())
        BackupSettingChange("$code · ${t(UiKey.TEXT_OFFICIAL_UIS_GRADE)}", before?.officialGrade ?: "—", after?.officialGrade ?: "—")
        BackupSettingChange("$code · ${t(UiKey.TEXT_COMPLETION_DATE)}", day(before?.fulfilledOnEpochDay), day(after?.fulfilledOnEpochDay))
    }
    changes.overrides.forEach { (before, after) ->
        val code = codes[(after ?: before)?.courseId].orEmpty()
        BackupSettingChange("$code · ${t(UiKey.BACKUP_MANUAL_GRADE)}", before?.grade ?: "—", after?.grade ?: "—")
    }
    changes.scales.forEach { (before, after) ->
        val code = codes[(after ?: before)?.courseId].orEmpty()
        BackupSettingChange("$code · ${t(UiKey.TEXT_ASSESSMENT_SCALE)}", before.thresholds(), after.thresholds())
    }
    changes.exams.forEach { (before, after) ->
        val code = codes[(after ?: before)?.courseId].orEmpty()
        BackupSettingChange("$code · ${t(UiKey.TEXT_EXAM)}", before.examDetails(), after.examDetails())
    }
    changes.assessments.forEach { (before, after) ->
        val item = after ?: requireNotNull(before)
        BackupSettingChange("${codes[item.courseId].orEmpty()} · ${item.title}", before.assessmentDetails(), after.assessmentDetails())
    }
    changes.tasks.forEach { (before, after) ->
        val item = after ?: requireNotNull(before)
        BackupSettingChange("${codes[item.courseId].orEmpty()} · ${item.title}", before.taskDetails(), after.taskDetails())
    }
}

private fun BackupCourse?.resultLabel(): String = this?.let { listOfNotNull(it.status, it.passFailResult).joinToString(" · ") } ?: "—"

private fun BackupGradeScale?.thresholds(): String = this?.let {
    "A ${aMin}% · B ${bMin}% · C ${cMin}% · D ${dMin}% · E ${eMin}%"
} ?: "—"

private fun BackupGradeItem?.assessmentDetails(): String = this?.let {
    listOfNotNull(it.title, "${it.earnedPoints}/${it.maxPoints}", it.dueDateEpochDay?.let(::day),
        t(if (it.completed) UiKey.TEXT_DONE else UiKey.BACKUP_PENDING_WORK),
        t(if (it.contributesToGrade) UiKey.TEXT_COUNTS_TOWARD_THE_FINAL_GRADE else UiKey.TEXT_EXCLUDED_FROM_THE_FINAL_GRADE),
        if (it.awaitingResult) t(UiKey.TEXT_AWAITING_GRADE) else null,
        if (it.requiredForExam) t(UiKey.TEXT_EXAM_ELIGIBILITY) else null,
        it.minimumPointsForExam?.let { points -> "${t(UiKey.TEXT_MINIMUM)} $points" },
    ).joinToString(" · ")
} ?: "—"

private fun BackupStudyTask?.taskDetails(): String = this?.let {
    listOfNotNull(it.title, it.description?.takeIf(String::isNotBlank), it.dueDateEpochDay?.let(::day),
        t(if (it.completed) UiKey.TEXT_DONE else UiKey.BACKUP_PENDING_WORK),
        it.maxPoints?.let { max -> "${it.earnedPoints ?: "—"}/$max" },
        if (it.requiredForExam) t(UiKey.TEXT_EXAM_ELIGIBILITY) else null,
        it.minimumPointsForExam?.let { points -> "${t(UiKey.TEXT_MINIMUM)} $points" },
    ).joinToString(" · ")
} ?: "—"

private fun BackupExamInfo?.examDetails(): String = this?.let {
    listOfNotNull(it.dateEpochDay?.let(::day),
        listOfNotNull(it.startMinute?.let(::time), it.endMinute?.let(::time)).joinToString("–").ifEmpty { null },
        it.room?.takeIf(String::isNotBlank), "${it.attemptNumber}/${it.maxAttempts}",
        it.notes.takeIf(String::isNotBlank)).joinToString(" · ")
} ?: "—"

private fun day(value: Long?): String = value?.let {
    LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(TaktI18n.locale))
} ?: "—"

private fun time(value: Int): String = LocalTime.MIDNIGHT.plusMinutes(value.toLong()).toString()
