package com.kpyruy.takt.core.ui.components

import com.kpyruy.takt.core.model.ResolvedScheduleEvent

fun List<ResolvedScheduleEvent>.withLocalizedUisLessonTitles(courseTitles: Map<String, String>): List<ResolvedScheduleEvent> =
    map { lesson ->
        val title = if (lesson.id.startsWith("uis:")) courseTitles[lesson.courseId] else null
        if (title == null || title == lesson.title) lesson else lesson.copy(title = title)
    }
