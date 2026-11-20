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
    val docs = remember(courseCode) {
        listOf(
            DemoDocument("Prednaska_01_Uvod.pdf", "PDF · prednáška",
                "Úvod do predmetu. Základné pojmy, ciele a odporúčaná literatúra. Toto je iba simulovaný dokument."),
            DemoDocument("Cvicenie_02_Zadania.pdf", "PDF · cvičenie",
                "Modelové zadanie: vyriešte tri príklady a vysvetlite jednotlivé výpočtové kroky. Simulované údaje."),
            DemoDocument("Semestralny_projekt.pdf", "PDF · projekt",
                "Ukážkové požiadavky projektu: návrh riešenia, implementácia a krátka správa. Simulované údaje."),
            DemoDocument("Studijne_poznamky.txt", "TXT · poznámky",
                "Ukážkové študijné poznámky: definície, vzorce a príklady na precvičenie. Simulované údaje."),
        )
    }
    var selected by remember(courseCode) { mutableStateOf<DemoDocument?>(null) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Ukážkové dokumenty", style = MaterialTheme.typography.titleSmall)
        }
        Text("Simulované študijné materiály · bez pripojenia k UIS",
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
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Zavrieť") } },
        )
    }
}

@Composable
internal fun DemoCourseTeachersPanel() {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Vyučujúci", style = MaterialTheme.typography.titleSmall)
        }
        Text("Ing. Alex Demo, PhD. · prednášajúci",
            style = MaterialTheme.typography.bodyMedium)
        Text("Ukážkový vyučujúci · simulované údaje",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
