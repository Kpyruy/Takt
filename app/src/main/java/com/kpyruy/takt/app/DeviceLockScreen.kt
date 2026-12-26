package com.kpyruy.takt.app

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.*
import com.kpyruy.takt.core.ui.i18n.t

@Composable
internal fun DeviceLockScreen(message: String?, onUnlock: () -> Unit) {
    val activity = LocalActivity.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TaktIconButton(Icons.AutoMirrored.Outlined.ArrowBack, t(UiKey.ACTION_BACK), { activity?.finish() })
            Text(t(UiKey.TEXT_TAKT), style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).widthIn(max = 480.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            TaktOrbit()
            Spacer(Modifier.height(20.dp))
            Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(28.dp)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(t(UiKey.TEXT_YOUR_DATA_IS_PROTECTED), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(t(UiKey.TEXT_USE_YOUR_PHONE_SECURITY_TO_ACCESS_YOUR_DATA), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                message?.let { Text(t(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                TaktPrimaryButton(onClick = onUnlock, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Icon(Icons.Outlined.Fingerprint, null)
                    Spacer(Modifier.width(10.dp))
                    Text(t(UiKey.TEXT_UNLOCK))
                }
                TextButton(onClick = onUnlock) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t(UiKey.TEXT_USE_SCREEN_LOCK), textAlign = TextAlign.Center)
                }
            }
        }
    }
}
