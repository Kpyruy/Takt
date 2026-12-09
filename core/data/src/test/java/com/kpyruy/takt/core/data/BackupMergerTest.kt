package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.UiKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupMergerTest {
    private val local = BackupPayload(
        courses = listOf(BackupCourse("local", "PHY", "Local Physics", 5, 1, "enrolled", "COMPULSORY")),
        scheduleRules = listOf(BackupScheduleRule("local-rule", "local", "Local lesson", 1, 480, 590, "WEEKLY")),
        gradeItems = listOf(BackupGradeItem("grade-local", "local", "Quiz", "TEST", 7.0, 10.0, 1)),
    )
    private val file = BackupPayload(
        courses = listOf(BackupCourse("file", "PHY", "File Physics", 6, 1, "fulfilled", "COMPULSORY")),
        scheduleRules = listOf(BackupScheduleRule("file-rule", "file", "File lesson", 2, 600, 710, "WEEKLY")),
        gradeItems = listOf(BackupGradeItem("grade-file", "file", "Exam", "EXAM", 80.0, 100.0, 2)),
    )

    @Test fun selectiveRestoreKeepsIdenticalCodesInDifferentStudiesApart() {
        val first = local.courses.single().copy(id = "uis:1:101")
        val second = first.copy(id = "uis:2:100", title = "Other study")
        val phone = local.copy(
            courses = listOf(first, second),
            gradeItems = listOf(local.gradeItems.single().copy(courseId = second.id)),
            scheduleRules = emptyList(),
            courseNotes = listOf(BackupCourseNote("phone-note", second.id, "Phone", "Keep", 0)),
        )
        val incoming = file.copy(
            courses = listOf(first.copy(title = "New name", iconKey = "Science")),
            gradeItems = listOf(file.gradeItems.single().copy(courseId = first.id)),
            scheduleRules = listOf(file.scheduleRules.single().copy(courseId = first.id)),
            courseNotes = listOf(BackupCourseNote("file-note", first.id, "File", "Import", 0)),
        )
        for (courses in listOf(phone.courses, phone.courses.reversed())) {
            val review = BackupRestoreReview(phone.copy(courses = courses), incoming)
            for (sections in listOf(setOf(BackupSection.MATERIALS), setOf(
                BackupSection.SUBJECTS, BackupSection.ICONS, BackupSection.PROGRESS,
                BackupSection.MATERIALS, BackupSection.SCHEDULE,
            ))) {
                val selection = review.select(sections)
                assertEquals(setOf(first.id, second.id), selection.result.courses.map { it.id }.toSet())
                assertEquals(mapOf("phone-note" to second.id, "file-note" to first.id),
                    selection.result.courseNotes.associate { it.id to it.courseId })
                assertEquals(second, selection.result.courses.single { it.id == second.id })
                if (BackupSection.SUBJECTS in sections) {
                    assertEquals("New name", selection.result.courses.single { it.id == first.id }.title)
                    assertEquals("Science", selection.result.courses.single { it.id == first.id }.iconKey)
                    assertEquals(setOf(first.id, second.id), selection.result.gradeItems.map { it.courseId }.toSet())
                    assertEquals(first.id, selection.result.scheduleRules.single().courseId)
                }
            }
        }
    }

    @Test fun aliasesAndExactIdsOutrankCodeAndDoNotCollapseTwoSources() {
        val canonical = local.courses.single().copy(id = "uis:1:101")
        val phone = local.copy(courses = listOf(canonical), scheduleRules = emptyList(), gradeItems = emptyList(),
            courseIdAliases = listOf(BackupCourseIdAlias("old-id", canonical.id)))
        val old = file.courses.single().copy(id = "old-id", code = "RENAMED")
        val incoming = file.copy(courses = listOf(old), scheduleRules = emptyList(),
            gradeItems = listOf(file.gradeItems.single().copy(courseId = old.id)))
        val selected = BackupRestoreReview(phone, incoming).select(setOf(BackupSection.PROGRESS))
        assertEquals(canonical.id, selected.result.gradeItems.single().courseId)
        assertEquals(phone.courseIdAliases, selected.result.courseIdAliases)
        assertThrows(IllegalArgumentException::class.java) {
            BackupRestoreReview(phone, incoming.copy(courses = listOf(old, canonical)))
        }
    }

    @Test fun unclearCourseMappingKeepsScheduleAndCodeOnlyMetadataLocal() {
        val first = local.courses.single().copy(id = "uis:1:101")
        val second = first.copy(id = "uis:2:100", title = "Other study")
        val originalTeam = BackupTeachingTeam(first.code, listOf(BackupTeacher("123", "Original")))
        val phone = local.copy(courses = listOf(first, second), gradeItems = emptyList(),
            scheduleRules = listOf(local.scheduleRules.single().copy(courseId = first.id)),
            teaching = BackupTeaching(listOf(originalTeam)))
        val incoming = file.copy(gradeItems = emptyList(), teaching = BackupTeaching(
            listOf(originalTeam.copy(teachers = listOf(BackupTeacher("321", "Incoming"))))))
        val review = BackupRestoreReview(phone, incoming)
        val selected = review.select(setOf(BackupSection.SCHEDULE, BackupSection.TEACHERS, BackupSection.LANGUAGE))
        assertEquals(phone.scheduleRules, selected.result.scheduleRules)
        assertEquals(phone.teaching, selected.result.teaching)
        assertEquals(setOf(BackupSection.SCHEDULE, BackupSection.TEACHERS), selected.unavailableCourseLinks)
        assertFalse(review.select(setOf(BackupSection.SCHEDULE)).canApply)
    }

    @Test fun localCodeOnlyMetadataFollowsItsOriginalSubjectWhenCodesAreSwapped() {
        val first = local.courses.single().copy(id = "uis:1:101", code = "MAT")
        val other = first.copy(id = "uis:2:100", code = "PHY")
        val team = BackupTeachingTeam("MAT", listOf(BackupTeacher("123", "Original")))
        val documents = BackupDocumentCourse("a".repeat(64), "MAT", BackupDocumentListing(foldersFound = true))
        val phone = BackupPayload(courses = listOf(first, other), teaching = BackupTeaching(listOf(team)),
            courseDocuments = listOf(documents))
        val incoming = BackupPayload(courses = listOf(first.copy(code = "PHY"), other.copy(code = "MAT")))

        val result = BackupRestoreReview(phone, incoming).select(setOf(BackupSection.SUBJECTS)).result
        assertEquals(first.id, result.courses.single { it.code == "PHY" }.id)
        assertEquals(listOf(team.copy(courseCode = "PHY")), result.teaching?.teams)
        assertEquals(listOf(documents.copy(courseCode = "PHY")), result.courseDocuments)

        val sharedDestination = BackupPayload(courses = listOf(first.copy(code = "PHY"), other))
        val review = BackupRestoreReview(phone, sharedDestination)
        assertThrows(IllegalArgumentException::class.java) { review.select(setOf(BackupSection.SUBJECTS)) }
    }

    @Test fun documentCatalogFollowsExactCodeOwnerDuringCaseOnlySwap() {
        val first = local.courses.single().copy(id = "uis:1:101", code = "MAT")
        val other = first.copy(id = "uis:2:100", code = "mat")
        val documents = BackupDocumentCourse("a".repeat(64), "MAT", BackupDocumentListing(foldersFound = true))
        val phone = BackupPayload(courses = listOf(first, other), courseDocuments = listOf(documents))
        val file = BackupPayload(courses = listOf(first.copy(code = "mat"), other.copy(code = "MAT")))

        val result = BackupRestoreReview(phone, file).select(setOf(BackupSection.SUBJECTS)).result
        assertEquals(first.id, result.courses.single { it.code == "mat" }.id)
        assertEquals(listOf(documents.copy(courseCode = "mat")), result.courseDocuments)
    }

    @Test fun subjectImportCannotMakeLocalCodeOnlyMetadataAmbiguous() {
        val first = local.courses.single().copy(id = "uis:1:101", code = "MAT")
        val other = first.copy(id = "uis:2:100")
        val team = BackupTeachingTeam("MAT", listOf(BackupTeacher("123", "Original")))
        val phone = BackupPayload(courses = listOf(first), teaching = BackupTeaching(listOf(team)))
        val file = BackupPayload(courses = listOf(other), settings = BackupSettings(parityOverride = "ODD"))
        val review = BackupRestoreReview(phone, file)
        assertEquals("ODD", review.select(setOf(BackupSection.PREFERENCES)).result.settings.parityOverride)

        val error = assertThrows(IllegalArgumentException::class.java) {
            review.select(setOf(BackupSection.SUBJECTS))
        }
        assertEquals(UiKey.BACKUP_COURSE_IDENTITY_CONFLICT, error.message)
    }

    @Test fun scheduleOnlyKeepsLocalSubjectsAndProgressAndMapsCourseId() {
        val merged = BackupMerger.merge(local, file, setOf(BackupSection.SCHEDULE))
        assertEquals(local.courses, merged.courses)
        assertEquals(local.gradeItems, merged.gradeItems)
        assertEquals("file-rule", merged.scheduleRules.single().id)
        assertEquals("local", merged.scheduleRules.single().courseId)
    }

    @Test fun progressOnlyKeepsSubjectMetadataAndSchedule() {
        val merged = BackupMerger.merge(local, file, setOf(BackupSection.PROGRESS))
        assertEquals("Local Physics", merged.courses.single().title)
        assertEquals("fulfilled", merged.courses.single().status)
        assertEquals(local.scheduleRules, merged.scheduleRules)
        assertEquals("local", merged.gradeItems.single().courseId)
    }

    @Test fun officialGradeAndDateBelongToProgressSection() {
        val phone = local.copy(courses = local.courses.map { it.copy(officialGrade = "C", fulfilledOnEpochDay = 10) })
        val backup = file.copy(courses = file.courses.map { it.copy(officialGrade = "B", fulfilledOnEpochDay = 20) })
        val subjects = BackupMerger.merge(phone, backup, setOf(BackupSection.SUBJECTS)).courses.single()
        assertEquals("C", subjects.officialGrade)
        assertEquals(10L, subjects.fulfilledOnEpochDay)
        val progress = BackupMerger.merge(phone, backup, setOf(BackupSection.PROGRESS)).courses.single()
        assertEquals("B", progress.officialGrade)
        assertEquals(20L, progress.fulfilledOnEpochDay)
    }

    @Test fun subjectsOnlyDoesNotRestoreFileResultOverEmptyLocalResult() {
        val phone = local.copy(courses = local.courses.map { it.copy(passFailResult = null) })
        val backup = file.copy(courses = file.courses.map { it.copy(passFailResult = "PASSED") })
        val merged = BackupMerger.merge(phone, backup, setOf(BackupSection.SUBJECTS))
        assertEquals(null, merged.courses.single().passFailResult)
    }

    @Test fun iconsCanComeFromFileWithoutChangingSubjectMetadata() {
        val phone = local.copy(courses = local.courses.map { it.copy(iconKey = "School") })
        val backup = file.copy(courses = file.courses.map { it.copy(iconKey = "Science") })
        val merged = BackupMerger.merge(phone, backup, setOf(BackupSection.ICONS))
        assertEquals("Science", merged.courses.single().iconKey)
        assertEquals("Local Physics", merged.courses.single().title)
        assertEquals(phone.gradeItems, merged.gradeItems)
    }

    @Test fun subjectImportKeepsPhoneIconUnlessIconsAreSelected() {
        val phone = local.copy(courses = local.courses.map { it.copy(iconKey = "School") })
        val backup = file.copy(courses = file.courses.map { it.copy(iconKey = "Science") })
        assertEquals("School", BackupMerger.merge(phone, backup, setOf(BackupSection.SUBJECTS)).courses.single().iconKey)
        assertEquals("Science", BackupMerger.merge(phone, backup,
            setOf(BackupSection.SUBJECTS, BackupSection.ICONS)).courses.single().iconKey)
    }

    @Test fun newSubjectIconAlsoRequiresIconSelection() {
        val backup = file.copy(courses = file.courses +
            BackupCourse("new", "CHEM", "Chemistry", 4, 1, "enrolled", "COMPULSORY", iconKey = "Science"))
        val subjects = BackupMerger.merge(local, backup, setOf(BackupSection.SUBJECTS))
        assertEquals(null, subjects.courses.first { it.code == "CHEM" }.iconKey)
        val withIcons = BackupMerger.merge(local, backup, setOf(BackupSection.SUBJECTS, BackupSection.ICONS))
        assertEquals("Science", withIcons.courses.first { it.code == "CHEM" }.iconKey)
    }

    @Test fun datesCanComeFromFileWithoutChangingOtherSettings() {
        val phone = local.copy(settings = BackupSettings(language = "ENGLISH",
            semesterPeriods = listOf(BackupSemesterPeriod(1, "2026-09-21", "2026-12-12"))))
        val backup = file.copy(settings = BackupSettings(language = "SLOVAK",
            semesterPeriods = listOf(BackupSemesterPeriod(1, "2026-09-22", "2026-12-13"))))
        val merged = BackupMerger.merge(phone, backup, setOf(BackupSection.PERIODS))
        assertEquals("ENGLISH", merged.settings.language)
        assertEquals("2026-09-22", merged.settings.semesterPeriods.single().studyStart)
        assertEquals(phone.courses, merged.courses)
    }

    @Test fun appearanceAndCurrentSemesterCanBeImportedIndependently() {
        val phone = local.copy(settings = BackupSettings(language = "ENGLISH", themeMode = "DARK",
            themeFamily = "BLUE", currentSemester = 1))
        val backup = file.copy(settings = BackupSettings(language = "ENGLISH", themeMode = "LIGHT",
            themeFamily = "PURPLE", currentSemester = 2))

        val appearance = BackupMerger.merge(phone, backup, setOf(BackupSection.APPEARANCE))
        assertEquals("LIGHT", appearance.settings.themeMode)
        assertEquals("PURPLE", appearance.settings.themeFamily)
        assertEquals(1, appearance.settings.currentSemester)

        val semester = BackupMerger.merge(phone, backup, setOf(BackupSection.CURRENT_SEMESTER))
        assertEquals("DARK", semester.settings.themeMode)
        assertEquals(2, semester.settings.currentSemester)
    }

    @Test fun reviewOffersOnlySectionsThatCanChangeData() {
        val phone = local.copy(settings = BackupSettings(language = "ENGLISH", themeFamily = "BLUE",
            currentSemester = 1))
        val backup = phone.copy(settings = phone.settings.copy(themeFamily = "GREEN", currentSemester = 2))
        assertEquals(setOf(BackupSection.APPEARANCE, BackupSection.CURRENT_SEMESTER),
            BackupMerger.changedSections(phone, backup))
    }

    @Test fun customThemesAreReviewedAndRestoredOnlyWithAppearance() {
        val phone = local.copy(settings = BackupSettings(language = "ENGLISH", currentSemester = 3,
            customThemes = listOf(BackupCustomColorTheme("local-theme", "Ocean", "#007E91")),
            selectedCustomThemeId = "local-theme"))
        val backup = phone.copy(settings = phone.settings.copy(
            customThemes = listOf(BackupCustomColorTheme("file-theme", "Rose", "#B52D67")),
            selectedCustomThemeId = "file-theme"))
        assertEquals(setOf(BackupSection.APPEARANCE), BackupMerger.changedSections(phone, backup))
        val appearance = BackupMerger.merge(phone, backup, setOf(BackupSection.APPEARANCE)).settings
        assertEquals(backup.settings.customThemes, appearance.customThemes)
        assertEquals("file-theme", appearance.selectedCustomThemeId)
        assertEquals("ENGLISH", appearance.language)
        assertEquals(3, appearance.currentSemester)
        assertEquals(phone.settings, BackupMerger.merge(phone, backup,
            setOf(BackupSection.PREFERENCES)).settings)
    }

    @Test fun otherPreferencesDoNotOverrideLanguageAppearanceOrSemester() {
        val phone = local.copy(settings = BackupSettings(language = "ENGLISH", themeMode = "DARK",
            currentSemester = 1, showHiddenLessons = false))
        val backup = file.copy(settings = BackupSettings(language = "SLOVAK", themeMode = "LIGHT",
            currentSemester = 2, showHiddenLessons = true))
        val merged = BackupMerger.merge(phone, backup, setOf(BackupSection.PREFERENCES))
        assertEquals("ENGLISH", merged.settings.language)
        assertEquals("DARK", merged.settings.themeMode)
        assertEquals(1, merged.settings.currentSemester)
        assertEquals(true, merged.settings.showHiddenLessons)
    }

    @Test fun reviewIgnoresStorageOrderWhenValuesMatch() {
        val first = local.copy(courses = local.courses +
            BackupCourse("second", "CHEM", "Chemistry", 4, 1, "enrolled", "COMPULSORY"))
        val reordered = first.copy(courses = first.courses.reversed())
        assertEquals(emptySet<BackupSection>(), BackupMerger.changedSections(first, reordered))
    }

    @Test fun reviewAndRestoreAgreeOnLessonRebinding() {
        val phone = BackupPayload(courses = listOf(local.courses.single().copy(id = "phone-mat", code = "MAT")))
        val backup = BackupPayload(
            courses = listOf(file.courses.single().copy(id = "file-mat", code = "MAT"),
                file.courses.single().copy(id = "file-other", code = "OTHER")),
            scheduleRules = listOf(file.scheduleRules.single().copy(id = "rule-mat", courseId = "file-mat"),
                file.scheduleRules.single().copy(id = "rule-unknown", courseId = "file-other")),
        )
        val review = prepareBackupRestoreReview(BackupPayloadCodec.encode(phone), BackupPayloadCodec.encode(backup))
        val sections = mutableSetOf(BackupSection.SCHEDULE)
        val selection = review.select(sections)
        sections += BackupSection.SUBJECTS

        assertEquals(setOf(BackupSection.SCHEDULE), selection.sections)
        assertEquals("phone-mat", selection.result.scheduleRules.single { it.id == "rule-mat" }.courseId)
        assertNull(selection.result.scheduleRules.single { it.id == "rule-unknown" }.courseId)
        assertEquals("file-other", review.select(sections).result.scheduleRules.single { it.id == "rule-unknown" }.courseId)
    }

    @Test fun backupUisSemesterAloneDoesNotOfferCurrentSemester() {
        val review = prepareBackupRestoreReview(BackupPayloadCodec.encode(local),
            BackupPayloadCodec.encode(local.copy(uisCurrentSemester = 3)))

        assertEquals(emptySet<BackupSection>(), review.differing)
        assertNull(review.select(setOf(BackupSection.CURRENT_SEMESTER)).result.uisCurrentSemester)
    }

    @Test fun cannotPrepareSelectionWithConflictingCourseIds() {
        val source = BackupPayload(courses = listOf(file.courses.single().copy(id = "local", code = "OTHER")))
        val review = prepareBackupRestoreReview(BackupPayloadCodec.encode(local), BackupPayloadCodec.encode(source))

        assertThrows(IllegalArgumentException::class.java) { review.select(setOf(BackupSection.SUBJECTS)) }
    }

    @Test fun retryRecognizesStoredSettingsButDoesNotIgnoreUisSemesterEdits() {
        val source = local.copy(settings = local.settings.copy(homeWorkFilter = BackupHomeWorkFilter(period = "SEVEN_CLASS_DAYS")))
        val review = prepareBackupRestoreReview(BackupPayloadCodec.encode(local), BackupPayloadCodec.encode(source))
        val selection = review.select(setOf(BackupSection.PREFERENCES))
        val stored = local.copy(settings = local.settings.copy(homeWorkFilter = BackupHomeWorkFilter(period = "SEVEN_DAYS")))

        assertTrue(BackupMerger.sameRestoreResult(stored, selection.result))
        assertFalse(BackupMerger.sameRestoreResult(stored.copy(uisCurrentSemester = 3), selection.result))
    }
    @Test fun retryRecognizesTheSameWallpaperBytesButPreservesCatalogOrder() {
        val courses = local.courses + local.courses.single().copy(id = "math", code = "MAT")
        val owner = "a".repeat(64)
        val catalog = courses.map { BackupDocumentCourse(owner, it.code, BackupDocumentListing()) }
        val phone = local.copy(courses = courses, courseDocuments = catalog)
        val photo = BackupWallpaper.fromBytes(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0, 1))
        val source = phone.copy(settings = phone.settings.copy(wallpaperRecorded = true,
            wallpaper = photo.copy(jpegBase64 = photo.jpegBase64.trimEnd('='))))
        val review = prepareBackupRestoreReview(BackupPayloadCodec.encode(phone), BackupPayloadCodec.encode(source))
        val result = review.select(setOf(BackupSection.APPEARANCE)).result
        val stored = result.copy(settings = result.settings.copy(wallpaper = photo.copy(name = "stored.jpg")))

        assertTrue(BackupMerger.changedSections(stored, result).isEmpty())
        assertTrue(BackupMerger.sameRestoreResult(stored, result))
        assertFalse(BackupMerger.sameRestoreResult(stored.copy(courseDocuments = catalog.reversed()), result))
    }

    @Test fun preparedReviewAndSelectionProtectNestedCollections() {
        val filter = BackupHomeWorkFilter(types = listOf("TEST", "EXAM"))
        val phone = local.copy(settings = local.settings.copy(homeWorkFilter = filter))
        val review = prepareBackupRestoreReview(BackupPayloadCodec.encode(phone), BackupPayloadCodec.encode(file))
        val selection = review.select(setOf(BackupSection.SCHEDULE))

        assertThrows(UnsupportedOperationException::class.java) {
            (review.local.settings.homeWorkFilter.types as MutableList).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (selection.result.scheduleRules as MutableList).clear()
        }
        assertEquals(filter, selection.result.settings.homeWorkFilter)
        assertEquals("file-rule", selection.result.scheduleRules.single().id)
    }

    @Test fun progressOnlyDetachesUnavailableLessonRatherThanSilencingReminders() {
        val source = file.copy(gradeItems = listOf(file.gradeItems.single().copy(type = "TEST", lessonId = "file-rule")))
        val merged = BackupMerger.merge(local, source, setOf(BackupSection.PROGRESS))
        assertEquals(null, merged.gradeItems.single().lessonId)
        val together = BackupMerger.merge(local, source, setOf(BackupSection.PROGRESS, BackupSection.SCHEDULE))
        assertEquals("file-rule", together.gradeItems.single().lessonId)
    }
    @Test fun scheduleReplacementDetachesLocalTestsWhoseLessonDisappeared() {
        val phone = local.copy(gradeItems = listOf(local.gradeItems.single().copy(type = "TEST", lessonId = "local-rule")))
        val merged = BackupMerger.merge(phone, file, setOf(BackupSection.SCHEDULE))
        assertEquals(null, merged.gradeItems.single().lessonId)
    }
    @Test fun equalLessonIdsInDifferentCoursesDoNotRetainFalseAssociation() {
        val phone = local.copy(courses = local.courses + local.courses.single().copy(id = "other", code = "OTHER"),
            scheduleRules = listOf(local.scheduleRules.single().copy(id = "file-rule", courseId = "other")))
        val source = file.copy(gradeItems = listOf(file.gradeItems.single().copy(type = "TEST", lessonId = "file-rule")))
        assertEquals(null, BackupMerger.merge(phone, source, setOf(BackupSection.PROGRESS)).gradeItems.single().lessonId)
    }

    @Test fun detachedImportedTestStillProducesADateOnlyReminder() {
        val date = java.time.LocalDate.of(2026, 10, 22)
        val incoming = file.copy(gradeItems = listOf(file.gradeItems.single().copy(type = "TEST", lessonId = "file-rule",
            dueDateEpochDay = date.toEpochDay(), completed = false)))
        val merged = BackupMerger.merge(local, incoming, setOf(BackupSection.PROGRESS))
        val settings = com.kpyruy.takt.core.model.AppSettings(reminders = com.kpyruy.takt.core.model.ReminderSettings(enabled = true)
            .withRule(com.kpyruy.takt.core.model.ReminderCategory.TEST, com.kpyruy.takt.core.model.ReminderRule(true, listOf(1440))))
        val courses = listOf(com.kpyruy.takt.core.model.Course("local", "PHY", "Physics", 5, 1, com.kpyruy.takt.core.model.CourseStatus.ENROLLED))
        val snapshot = PlanningSnapshot(courses, emptyList(), merged.scheduleRules.map { it.toEntity().toDomain() },
            emptyList(), emptyList(), emptyList(), merged.gradeItems.map { it.toEntity().toDomain() }, settings)
        val reminders = ReminderPlanner.plan(snapshot, java.time.Instant.parse("2026-10-14T06:00:00Z"), java.time.ZoneId.of("Europe/Bratislava"))
            .filter { it.category == com.kpyruy.takt.core.model.ReminderCategory.TEST }
        org.junit.Assert.assertTrue(reminders.isNotEmpty())
        org.junit.Assert.assertTrue(reminders.all { it.dateOnly })
    }

}
