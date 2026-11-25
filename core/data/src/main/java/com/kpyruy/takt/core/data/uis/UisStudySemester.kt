package com.kpyruy.takt.core.data.uis

private val studyTerm = Regex("""\bterm\s+(\d+)\s*,\s*year\s+(\d+)\b""", RegexOption.IGNORE_CASE)

internal fun parseUisStudySemester(text: String): Int? {
    val match = studyTerm.find(text) ?: return null
    val term = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
    val year = match.groupValues[2].toIntOrNull()?.takeIf { it in 1..15 } ?: return null
    return (year - 1) * 2 + if (term % 2 == 1) 1 else 2
}
