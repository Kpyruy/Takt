package com.kpyruy.takt.feature.subjects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.ui.components.SectionCard

/**
 * Offline START fixtures. This panel deliberately has no UIS/document-store dependency.
 * Document previews are simulated, never real downloaded files.
 */
private data class DemoDocument(val name: String, val description: String, val preview: String)

@Composable
internal fun DemoCourseDocumentsPanel(courseCode: String) {
    val docs = listOf(
        DemoDocument("Prednaska_01_Uvod.pdf", stringResource(R.string.demo_doc_lecture),
            stringResource(R.string.demo_doc_lecture_preview)),
        DemoDocument("Cvicenie_02_Zadania.pdf", stringResource(R.string.demo_doc_exercises),
            stringResource(R.string.demo_doc_exercises_preview)),
        DemoDocument("Semestralny_projekt.pdf", stringResource(R.string.demo_doc_project),
            stringResource(R.string.demo_doc_project_preview)),
        DemoDocument("Studijne_poznamky.txt", stringResource(R.string.demo_doc_notes),
            stringResource(R.string.demo_doc_notes_preview)),
    )
    var selected by remember(courseCode) { mutableStateOf<DemoDocument?>(null) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.demo_documents_title), style = MaterialTheme.typography.titleSmall)
        }
        Text(stringResource(R.string.demo_documents_subtitle),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        docs.forEach { document ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { selected = document }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(document.name, style = MaterialTheme.typography.bodyMedium)
                    Text(document.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null)
            }
        }
    }
    selected?.let { document ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(document.name) },
            text = { Text(document.preview) },
            confirmButton = { TextButton(onClick = { selected = null }) { Text(stringResource(R.string.demo_close)) } },
        )
    }
}

@Composable
internal fun DemoCourseTeachersPanel() {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.demo_teachers_title), style = MaterialTheme.typography.titleSmall)
        }
        Text(stringResource(R.string.demo_teacher_name),
            style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.demo_teacher_subtitle),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
