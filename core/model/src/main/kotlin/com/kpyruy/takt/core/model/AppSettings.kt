package com.kpyruy.takt.core.model

import java.time.LocalDate
import java.time.temporal.WeekFields

enum class CancellationDisplayStyle {
    STRIKETHROUGH,
    HIDDEN,
    MARKED,
}

enum class ParityOverride {
    AUTO,
    EVEN,
    ODD,
}

enum class CardAppearance {
    GLASS,
    ELEVATED,
    TONAL_FILLED,
}

enum class ThemeFamily {
    BLUE,
    GREEN,
    PURPLE,
    WARM,
    MONOCHROME,
    ROSE,
    AMBER,
    CYAN,
}

/** An editable theme has only user-visible metadata; its id keeps selection stable on rename. */
data class CustomColorTheme(
    val id: String,
    val name: String,
    val primaryHex: String,
    /** Null retains the derived accent of themes saved before independent role editing. */
    val secondaryHex: String? = null,
    val tertiaryHex: String? = null,
) {
    val primaryArgb: Int get() = (0xFF000000L or primaryHex.removePrefix("#").toLong(16)).toInt()
    val secondaryArgb: Int? get() = secondaryHex?.let { (0xFF000000L or it.removePrefix("#").toLong(16)).toInt() }
    val tertiaryArgb: Int? get() = tertiaryHex?.let { (0xFF000000L or it.removePrefix("#").toLong(16)).toInt() }

    fun normalizedOrNull(): CustomColorTheme? {
        val cleanName = name.trim()
        val cleanHex = normalizeThemeHex(primaryHex) ?: return null
        val cleanSecondary = secondaryHex?.let { normalizeThemeHex(it) ?: return null }
        val cleanTertiary = tertiaryHex?.let { normalizeThemeHex(it) ?: return null }
        if (id.isBlank() || id.length > 128 || cleanName.isEmpty() || cleanName.length > 40) return null
        return copy(name = cleanName, primaryHex = cleanHex, secondaryHex = cleanSecondary, tertiaryHex = cleanTertiary)
    }
}

fun normalizeThemeHex(value: String): String? = value.trim().removePrefix("#")
    .takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }?.let { "#${it.uppercase(java.util.Locale.ROOT)}" }

fun normalizeCustomThemes(themes: List<CustomColorTheme>): List<CustomColorTheme> =
    themes.mapNotNull { it.normalizedOrNull() }.distinctBy { it.id }

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppLanguage {
    UKRAINIAN,
    ENGLISH,
    SLOVAK,
}

enum class CourseNameLanguage { FOLLOW_APP, ENGLISH, SLOVAK }

enum class UisRefreshFrequency { MANUAL, EVERY_ENTRY, DAILY, WEEKLY, MONTHLY, TEACHING_START }

data class UisAutoSyncSettings(
    val progress: UisRefreshFrequency = UisRefreshFrequency.EVERY_ENTRY,
    val subjects: UisRefreshFrequency = UisRefreshFrequency.EVERY_ENTRY,
    val periods: UisRefreshFrequency = UisRefreshFrequency.MANUAL,
    val timetable: UisRefreshFrequency = UisRefreshFrequency.TEACHING_START,
    val applyProgressAutomatically: Boolean = true,
)

enum class AddButtonPlacement { CENTER, FLOATING }

enum class WeekLayout {
    TIMETABLE,
    COMPACT_LIST,
}

enum class ExamLayout(val label: String) {
    DATE_TILES(UiKey.UIS_EXAM_DATE_TILES),
    AGENDA(UiKey.UIS_EXAM_AGENDA),
}

data class AppSettings(
    val cancellationStyle: CancellationDisplayStyle = CancellationDisplayStyle.STRIKETHROUGH,
    val showHiddenLessons: Boolean = false,
    val parityOverride: ParityOverride = ParityOverride.AUTO,
    val cardAppearance: CardAppearance = CardAppearance.GLASS,
    val themeFamily: ThemeFamily = ThemeFamily.BLUE,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val weekLayout: WeekLayout = WeekLayout.TIMETABLE,
    val homeWorkFilter: HomeWorkFilter = HomeWorkFilter(),
    val semesterPeriods: Map<Int, SemesterPeriod> = emptyMap(),
    val currentSemester: Int? = null,
    val uisCurrentSemester: Int? = null,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val courseNameLanguage: CourseNameLanguage = CourseNameLanguage.FOLLOW_APP,
    val ukrainianCourseNameFallback: CourseNameLanguage = CourseNameLanguage.ENGLISH,
    val uisAutoSync: UisAutoSyncSettings = UisAutoSyncSettings(),
    val customThemes: List<CustomColorTheme> = emptyList(),
    val selectedCustomThemeId: String? = null,
    val reminders: ReminderSettings = ReminderSettings(),
    /** App-private imported file name; never a picker URI or a portable backup field. */
    val customWallpaper: String? = null,
    val addButtonPlacement: AddButtonPlacement = AddButtonPlacement.CENTER,
    /** Derived from the cached active study, separate from saved semester selections. */
    val cachedStudySemester: Int? = null,
    val examLayout: ExamLayout = ExamLayout.AGENDA,
) {
    val effectiveUisSemester: Int? get() = uisCurrentSemester ?: cachedStudySemester
    val selectedCustomTheme: CustomColorTheme?
        get() = customThemes.firstOrNull { it.id == selectedCustomThemeId }?.normalizedOrNull()

    fun normalizedAppearance(): AppSettings {
        val themes = normalizeCustomThemes(customThemes)
        return copy(customThemes = themes, customWallpaper = normalizeWallpaperReference(customWallpaper),
            selectedCustomThemeId = selectedCustomThemeId?.takeIf { id -> themes.any { it.id == id } })
    }

    fun displayCourseTitle(course: Course): String {
        val selected = when (courseNameLanguage) {
            CourseNameLanguage.FOLLOW_APP -> when (language) {
                AppLanguage.ENGLISH -> CourseNameLanguage.ENGLISH
                AppLanguage.SLOVAK -> CourseNameLanguage.SLOVAK
                AppLanguage.UKRAINIAN -> ukrainianCourseNameFallback
            }
            else -> courseNameLanguage
        }
        return (if (selected == CourseNameLanguage.SLOVAK) course.titleSk else course.titleEn)
            ?.takeIf { it.isNotBlank() } ?: course.title
    }
    fun displayStudyTitle(study: StudentStudy): String {
        val localized = when (language) {
            AppLanguage.ENGLISH -> study.titleEn
            AppLanguage.SLOVAK -> study.titleSk
            AppLanguage.UKRAINIAN -> if (ukrainianCourseNameFallback == CourseNameLanguage.SLOVAK) study.titleSk else study.titleEn
        }
        return localized?.takeIf { it.isNotBlank() } ?: study.title
    }
    fun effectiveCurrentSemester(courses: List<Course>, date: LocalDate = LocalDate.now()): Int? {
        effectiveUisSemester?.let { return it }
        val configured = semesterPeriods.entries.singleOrNull { (_, period) ->
            period.containsStudyDate(date) || period.containsExamDate(date)
        }?.key
        val manual = currentSemester?.takeIf { selected -> courses.any { it.semester == selected } }
        // A course's place in the UIS plan does not identify the student's current semester.
        if (courses.any { it.id.startsWith("uis:") }) return configured ?: manual
        return manual ?: configured ?: courses.filter { it.status == CourseStatus.ENROLLED }.maxOfOrNull { it.semester }
            ?: courses.filter { it.status != CourseStatus.FULFILLED && it.status != CourseStatus.NOT_NEEDED }
                .minOfOrNull { it.semester }
            ?: courses.maxOfOrNull { it.semester }
    }

    fun withCachedStudySemester(snapshot: StudentHubSnapshot?): AppSettings {
        val cached = snapshot?.currentStudy()?.takeIf { it.active }?.currentSemester
        return copy(cachedStudySemester = cached)
    }

    fun academicSemester(course: Course, current: Int?): Int =
        if (course.status == CourseStatus.ENROLLED) current ?: course.semester else course.semester

    fun effectiveParity(date: LocalDate): WeekParity = when (parityOverride) {
        ParityOverride.AUTO -> WeekParity.fromIsoWeek(
            date.get(WeekFields.ISO.weekOfWeekBasedYear())
        )
        ParityOverride.EVEN -> WeekParity.EVEN
        ParityOverride.ODD -> WeekParity.ODD
    }

    fun allowsRecurringLesson(rule: ScheduleRule, courseSemesters: Map<String, Int>, date: LocalDate): Boolean {
        val semester = rule.courseId?.let(courseSemesters::get) ?: return true
        return semesterPeriods[semester]?.allowsRecurringLesson(date) ?: true
    }

    fun assessmentPhase(semester: Int, date: LocalDate): AssessmentPhase =
        semesterPeriods[semester]?.assessmentPhase(date) ?: AssessmentPhase.STUDY

    fun assessmentPhase(course: Course, date: LocalDate, current: Int? = null): AssessmentPhase =
        semesterPeriods[academicSemester(course, current)]?.assessmentPhase(date)
            ?: if (course.gradingType == CourseGradingType.EXAM_LETTER) AssessmentPhase.EXAM
            else AssessmentPhase.STUDY

    fun filterScheduleEvents(events: List<ResolvedScheduleEvent>): List<ResolvedScheduleEvent> {
        if (cancellationStyle != CancellationDisplayStyle.HIDDEN || showHiddenLessons) {
            return events
        }
        return events.filter { it.status != ScheduleEventStatus.CANCELLED }
    }
}

/** Only store-owned immutable file names may be resolved under the wallpaper directory. */
fun normalizeWallpaperReference(value: String?): String? = value?.takeIf {
    it.matches(Regex("wallpaper-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg"))
}
