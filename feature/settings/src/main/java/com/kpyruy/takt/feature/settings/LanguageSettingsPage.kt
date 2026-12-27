package com.kpyruy.takt.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.AppLanguage
import com.kpyruy.takt.core.model.CourseNameLanguage
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.*
import com.kpyruy.takt.core.ui.i18n.t
import com.kpyruy.takt.core.ui.i18n.TaktI18n

private val appLanguages = listOf(AppLanguage.ENGLISH, AppLanguage.UKRAINIAN, AppLanguage.SLOVAK)
private val courseLanguages = listOf(CourseNameLanguage.ENGLISH, CourseNameLanguage.SLOVAK)

private fun AppLanguage.nativeName() = when (this) {
    AppLanguage.ENGLISH -> t(UiKey.TEXT_ENGLISH)
    AppLanguage.UKRAINIAN -> TaktI18n.text(UiKey.TEXT_UKRAINIAN, this)
    AppLanguage.SLOVAK -> t(UiKey.TEXT_SLOVEN_INA)
}

@Composable
fun AppLanguageChoices(selected: AppLanguage, onSelect: (AppLanguage) -> Unit) {
    TaktSegmentedTabs(appLanguages.map { it.nativeName() }, appLanguages.indexOf(selected),
        { onSelect(appLanguages[it]) }, tabTag = { "onboarding-language-${appLanguages[it].name}" })
}

@Composable
internal fun CourseLanguageChoices(selected: CourseNameLanguage, onSelect: (CourseNameLanguage) -> Unit) {
    TaktSegmentedTabs(listOf(t(UiKey.TEXT_ENGLISH), t(UiKey.TEXT_SLOVEN_INA)), courseLanguages.indexOf(selected),
        { onSelect(courseLanguages[it]) }, tabTag = { "course-fallback-${courseLanguages[it].name}" })
}

@Composable
internal fun LanguageSettingsPage(
    selected: AppLanguage,
    courseNameLanguage: CourseNameLanguage,
    ukrainianFallback: CourseNameLanguage,
    onBack: () -> Unit,
    onSelected: (AppLanguage) -> Unit,
    onCourseNameSelected: (CourseNameLanguage) -> Unit,
    onUkrainianFallbackSelected: (CourseNameLanguage) -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        ScreenHeader(title = t(UiKey.TEXT_LANGUAGE), navigation = {
            TaktIconButton(Icons.AutoMirrored.Outlined.ArrowBack, t(UiKey.ACTION_BACK), onBack)
        })
        LanguagePanel(Icons.Outlined.Language, UiKey.TEXT_APPLICATION_LANGUAGE) {
            appLanguages.forEach { language ->
                LanguageRow(language.nativeName(), language == selected, "language-${language.name}") { onSelected(language) }
            }
        }
        LanguagePanel(Icons.Outlined.School, UiKey.TEXT_COURSE_NAME_LANGUAGE) {
            val follow = courseNameLanguage == CourseNameLanguage.FOLLOW_APP
            LanguageRow(t(UiKey.TEXT_FOLLOW_APP_LANGUAGE), follow, "course-name-FOLLOW_APP") {
                onCourseNameSelected(CourseNameLanguage.FOLLOW_APP)
            }
            courseLanguages.forEach { language ->
                LanguageRow(t(if (language == CourseNameLanguage.ENGLISH) UiKey.TEXT_ENGLISH else UiKey.TEXT_SLOVEN_INA),
                    language == courseNameLanguage, "course-name-${language.name}") { onCourseNameSelected(language) }
            }
            if (selected == AppLanguage.UKRAINIAN && follow) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Translate, null, tint = MaterialTheme.colorScheme.primary)
                    Text(t(UiKey.COURSE_LANGUAGE_FALLBACK), style = MaterialTheme.typography.bodyMedium)
                }
                CourseLanguageChoices(ukrainianFallback, onUkrainianFallbackSelected)
            }
        }
    }
}

@Composable
private fun LanguagePanel(icon: ImageVector, title: String, options: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(26.dp)).padding(12.dp)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(t(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.selectableGroup(), content = options)
    }
}

@Composable
private fun LanguageRow(label: String, selected: Boolean, tag: String, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)
        .background(colors.primary.copy(alpha = if (selected) .12f else 0f), RoundedCornerShape(16.dp))
        .selectable(selected, role = Role.RadioButton, onClick = onSelect)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            color = if (selected) colors.primary else colors.onSurface)
        if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(24.dp)
            .background(colors.primary, CircleShape).padding(4.dp), tint = colors.onPrimary)
    }
}
