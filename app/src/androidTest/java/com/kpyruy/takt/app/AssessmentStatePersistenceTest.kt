package com.kpyruy.takt.app

import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kpyruy.takt.core.data.*
import com.kpyruy.takt.core.database.*
import com.kpyruy.takt.core.model.*
import com.kpyruy.takt.core.ui.theme.TaktTheme
import com.kpyruy.takt.feature.subjects.AddGradeItemForm
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AssessmentStatePersistenceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun historicalLessonLinkSurvivesReopeningAndSavingAssessment() =
        verifyHistoricalLessonLink(moveLesson = false)

    @Test fun movedHistoricalLessonLinkSurvivesSavingWhenAnotherLessonRemainsOnTheSourceDate() =
        verifyHistoricalLessonLink(moveLesson = true)

    private fun verifyHistoricalLessonLink(moveLesson: Boolean) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TaktDatabase::class.java).build()
        val prefsName = "takt-assessment-history-${System.nanoTime()}"
        val settings = SharedPreferencesAppSettingsRepository(context, prefsName)
        val grades = RoomGradeRepository(db)
        val schedule = RoomScheduleRepository(db)
        val courseId = "historical-course"
        val historicalDate = LocalDate.of(2025, 9, 1)
        val historicalRule = ScheduleRule(
            id = "historical-lesson",
            courseId = courseId,
            title = "Seminar",
            dayOfWeek = historicalDate.dayOfWeek,
            startTime = LocalTime.of(11, 0),
            endTime = LocalTime.of(12, 0),
            recurrence = ScheduleRecurrence.WEEKLY,
        )
        var saved: GradeItem? = null
        var visible by mutableStateOf(true)
        try {
            val initial = runBlocking {
                settings.setSemesterPeriods(mapOf(3 to SemesterPeriod(
                    studyStart = historicalDate.plusWeeks(1),
                    studyEnd = historicalDate.plusWeeks(12),
                )))
                db.courseDao().insertAll(listOf(CourseEntity(
                    courseId, "HIST", "Historical course", 5, 3, "enrolled", "COMPULSORY", null,
                )))
                schedule.upsertRule(historicalRule)
                if (moveLesson) schedule.upsertException(ScheduleException(
                    "move-historical-lesson", historicalRule.id, historicalDate, ScheduleExceptionType.MOVED,
                    replacementDate = historicalDate.plusDays(2),
                ))
                schedule.upsertOneOffEvent(OneOffScheduleEvent(
                    "extra-lesson", courseId, "Extra lesson", historicalDate,
                    LocalTime.of(8, 0), LocalTime.of(9, 0), type = OneOffScheduleEventType.EXTRA,
                ))
                grades.upsertItem(GradeItem(
                    "historical-quiz", courseId, "Quiz", GradeItemType.TEST, 6.0, 10.0,
                    dueDate = historicalDate, lessonId = historicalRule.id,
                ))
                grades.observeItems(courseId).first().single()
            }
            compose.setContent {
                TaktTheme {
                    if (visible) AddGradeItemForm(
                        courseId, initialItem = initial, academicSemester = 3,
                        scheduleRepository = schedule, settingsRepository = settings,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        onSave = { saved = it },
                    )
                }
            }
            compose.onNodeWithTag("grade-details-trigger").performScrollTo().performClick()
            if (moveLesson) {
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithTag("grade-date-lesson-trigger").fetchSemanticsNodes().isNotEmpty()
                }
            } else {
                val historicalSelection = hasTestTag("grade-date-lesson-trigger") and hasText("11:00–12:00")
                compose.waitUntil(5_000) {
                    compose.onAllNodes(historicalSelection).fetchSemanticsNodes().isNotEmpty()
                }
            }
            compose.onNodeWithTag("grade-details-done").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("grade-details").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("grade-save").performScrollTo().performClick()
            val updated = compose.runOnIdle { requireNotNull(saved) }
            val persisted = runBlocking {
                grades.upsertItem(updated)
                grades.observeItems(courseId).first().single()
            }
            assertEquals(initial.lessonId, persisted.lessonId)
            assertEquals(initial.dueDate, persisted.dueDate)
        } finally {
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test fun schema17DefaultsPreserveOldResultsAndNewFlagsRoundTripThroughBackup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "takt-assessment-migration-${System.nanoTime()}.db"
        val json = org.json.JSONObject(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context.assets
            .open("com.kpyruy.takt.core.database.TaktDatabase/17.json").bufferedReader().use { it.readText() }).getJSONObject("database")
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            val entities = json.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
            }
            val setup = json.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO courses(id,code,title,credits,semester,status,requirementType) VALUES('course','CODE','Course',5,3,'enrolled','COMPULSORY')")
            old.execSQL("INSERT INTO grade_items(id,courseId,title,type,earnedPoints,maxPoints,recordedAtEpochMillis,completed,requiredForExam,minimumPointsForExam) VALUES('test','course','Test','TEST',6,10,1,1,1,5)")
            old.version = 17
        }
        val db = Room.databaseBuilder(context,TaktDatabase::class.java,name).addMigrations(TaktDatabase.MIGRATION_17_18, TaktDatabase.MIGRATION_18_19, TaktDatabase.MIGRATION_19_20, TaktDatabase.MIGRATION_20_21, TaktDatabase.MIGRATION_21_22).build()
        try {
            val grades = RoomGradeRepository(db)
            val original = grades.observeItems("course").first().single()
            assertTrue(original.completed);assertTrue(original.contributesToGrade);assertFalse(original.awaitingResult)
            assertEquals(6.0, original.earnedPoints, 0.0)
            val waiting = original.copy(completed=false, earnedPoints=0.0, contributesToGrade=false, awaitingResult=true)
            grades.upsertItem(waiting)
            val backup = RoomBackupRepository(db,SharedPreferencesAppSettingsRepository(context))
            val exported = backup.exportJson()
            val payload = BackupPayloadCodec.decode(exported)
            assertFalse(payload.gradeItems.single().contributesToGrade)
            assertTrue(payload.gradeItems.single().awaitingResult)
            backup.importJson(exported)
            assertEquals(waiting, grades.observeItems("course").first().single())
            // Real old JSON has neither field; decode defaults keep previous grading behavior.
            val oldPayload = BackupPayloadCodec.decode("""{"version":8,"courses":[{"id":"course","code":"CODE","title":"Course","credits":5,"semester":3,"status":"enrolled","requirementType":"COMPULSORY"}],"gradeItems":[{"id":"old","courseId":"course","title":"Old","type":"TEST","earnedPoints":7.0,"maxPoints":10.0,"recordedAtEpochMillis":1}]}""")
            assertTrue(oldPayload.gradeItems.single().contributesToGrade);assertFalse(oldPayload.gradeItems.single().awaitingResult)
        } finally { db.close();context.deleteDatabase(name) }
    }
}
