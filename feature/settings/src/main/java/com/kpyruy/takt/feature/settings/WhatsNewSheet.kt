package com.kpyruy.takt.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.TaktFullSheet
import com.kpyruy.takt.core.ui.components.TaktPrimaryButton
import com.kpyruy.takt.core.ui.i18n.t
import kotlinx.coroutines.launch

private enum class WhatsNewPage(val title: String, val detail: String) {
    EXAMS(UiKey.WHATS_NEW_EXAMS, UiKey.WHATS_NEW_EXAMS_DETAIL),
    DAYS_OFF(UiKey.WHATS_NEW_DAYS_OFF, UiKey.WHATS_NEW_DAYS_OFF_DETAIL),
    TASKS(UiKey.WHATS_NEW_TASKS, UiKey.WHATS_NEW_TASKS_DETAIL),
    RESTORE(UiKey.WHATS_NEW_BACKUP, UiKey.WHATS_NEW_BACKUP_DETAIL),
}

@Composable
fun WhatsNewSheet(version: String, onDismiss: () -> Unit) {
    val pages = WhatsNewPage.entries
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val onLastPage = pager.currentPage == pages.lastIndex
    TaktFullSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().testTag("whats-new-sheet")
                .verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.NewReleases, contentDescription = null, modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Text(t(UiKey.WHATS_NEW_TITLE), modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall)
                Text("Takt $version", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxWidth().testTag("whats-new-pages"),
                // Measure all four pages so swipes cannot resize the sheet or move its footer.
                beyondViewportPageCount = pages.lastIndex,
            ) { index ->
                val page = pages[index]
                Column(Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WhatsNewVisual(page)
                    Column(Modifier.heightIn(min = 60.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(t(page.title), style = MaterialTheme.typography.titleLarge)
                        Text(t(page.detail), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    pages.forEachIndexed { index, page ->
                        val current = pager.currentPage == index
                        val pageTitle = t(page.title)
                        Box(
                            Modifier.size(48.dp)
                                .clickable(role = Role.Tab) {
                                    scope.launch { pager.animateScrollToPage(index) }
                                }.semantics {
                                    contentDescription = pageTitle
                                    selected = current
                                }.testTag("whats-new-page-$index"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.width(if (current) 16.dp else 5.dp).height(5.dp)
                                .background(if (current) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f), CircleShape))
                        }
                    }
                }
                TaktPrimaryButton(
                    onClick = {
                        if (onLastPage) onDismiss()
                        else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    },
                    modifier = Modifier.testTag("whats-new-next"),
                ) {
                    val next = t(UiKey.TEXT_NEXT)
                    val dismiss = t(UiKey.WHATS_NEW_DISMISS)
                    Box(contentAlignment = Alignment.Center) {
                        // Reserve space for both labels so the footer never reflows on the last page.
                        Text(if (onLastPage) next else dismiss,
                            Modifier.alpha(0f).clearAndSetSemantics { })
                        Text(if (onLastPage) dismiss else next)
                    }
                }
            }
        }
    }
}

@Composable
private fun WhatsNewVisual(page: WhatsNewPage) {
    val density = LocalDensity.current
    val frame = if (page == WhatsNewPage.EXAMS) Modifier else {
        Modifier.heightIn(max = 264.dp).aspectRatio(1.43f).clip(MaterialTheme.shapes.large)
    }
    Box(
        Modifier.fillMaxWidth().then(frame).clearAndSetSemantics { },
    ) {
        // Treat the sample interface like an illustration. The accompanying copy scales with the user's font setting.
        CompositionLocalProvider(LocalDensity provides Density(density.density)) {
            when (page) {
                WhatsNewPage.EXAMS -> ExamsReleaseVisual()
                WhatsNewPage.DAYS_OFF -> DayOffReleaseVisual()
                WhatsNewPage.TASKS -> TaskReleaseVisual()
                WhatsNewPage.RESTORE -> RestoreReleaseVisual()
            }
        }
    }
}
