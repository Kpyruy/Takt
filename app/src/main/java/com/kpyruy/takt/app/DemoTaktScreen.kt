package com.kpyruy.takt.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import android.view.Window
import com.kpyruy.takt.core.ui.components.TaktGlassBackground
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kpyruy.takt.core.model.DeviceAuthenticationResult
import com.kpyruy.takt.core.ui.i18n.TaktI18n
import com.kpyruy.takt.core.ui.theme.TaktTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DemoTaktScreen(app: TaktApplication, window: Window) {
    val data = app.dataContainer
    val settings by data.settingsRepository.settings.collectAsStateWithLifecycle()
    var ready by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) {
                data.backupRepository.recoverPendingRestore()
                seedInteractiveDemo(app.applicationContext, data)
            }
        }.onSuccess { ready = true }
            .onFailure { failure = it.message ?: "Demo initialization failed" }
    }
    SideEffect { TaktI18n.use(settings.language) }

    TaktTheme(settings = settings) {
        TaktSystemBars(window)
        TaktGlassBackground(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                Text(
                    text = stringResource(com.kpyruy.takt.R.string.demo_banner),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            when {
                failure != null -> Text(text = stringResource(com.kpyruy.takt.R.string.demo_error, failure.orEmpty()), modifier = Modifier.padding(24.dp))
                !ready -> androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
                else -> TaktApp(
                    planningSnapshot = data.planningSnapshot,
                    repository = data.studyPlanRepository,
                    scheduleRepository = data.scheduleRepository,
                    gradeRepository = data.gradeRepository,
                    studyContentRepository = data.studyContentRepository,
                    examRepository = data.examRepository,
                    settingsRepository = data.settingsRepository,
                    backupRepository = data.backupRepository,
                    documentStore = data.documentStore,
                    universityAccountRepository = data.universityAccountRepository,
                    authenticateDevice = { _, callback -> callback(DeviceAuthenticationResult.ERROR) },
                    appReleaseRepository = app.appReleaseRepository,
                    demoMode = true,
                )
            }
        }
        }
    }
}
