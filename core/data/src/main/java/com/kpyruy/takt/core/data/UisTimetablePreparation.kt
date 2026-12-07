package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.data.uis.UisTimetableItem
import com.kpyruy.takt.core.model.Course
import com.kpyruy.takt.core.model.OneOffScheduleEvent
import com.kpyruy.takt.core.model.OneOffScheduleEventType
import com.kpyruy.takt.core.model.ScheduleRecurrence
import com.kpyruy.takt.core.model.ScheduleRule
import java.util.UUID

internal data class PreparedUisTimetable(
    val rules: List<ScheduleRule>,
    val oneOffEvents: List<OneOffScheduleEvent>,
    val subjectByEventId: Map<String, String>,
)

internal fun prepareUisTimetable(
    studyId: String,
    items: List<UisTimetableItem>,
    remoteCourses: List<Course>,
    localCourses: List<Course>,
): PreparedUisTimetable {
    val localIdByRemoteId = remoteCourses.associate { it.id to localCourses.matchingUisCourse(it)?.id }
    val rules = mutableListOf<ScheduleRule>()
    val oneOffEvents = mutableListOf<OneOffScheduleEvent>()
    val subjectByEventId = mutableMapOf<String, String>()
    for (item in items) {
        val id = "uis:" + UUID.nameUUIDFromBytes(item.key.toByteArray(Charsets.UTF_8))
        val courseId = item.subjectId?.let { subject ->
            subjectByEventId[id] = subject
            localIdByRemoteId["uis:$studyId:$subject"]
        }
        val date = item.date
        if (date == null) {
            rules += ScheduleRule(id, courseId, item.title, item.day, item.start, item.end,
                ScheduleRecurrence.WEEKLY, item.room, item.lessonType)
        } else {
            oneOffEvents += OneOffScheduleEvent(id, courseId, item.title, date, item.start, item.end,
                item.room, OneOffScheduleEventType.BLOCK_ACTION, item.lessonType)
        }
    }
    return PreparedUisTimetable(rules, oneOffEvents, subjectByEventId)
}
