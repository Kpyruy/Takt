package com.kpyruy.takt.feature.home

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.SemesterReport
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.components.TaktChoiceMenu
import com.kpyruy.takt.core.ui.components.TaktChoiceMenuItem
import com.kpyruy.takt.core.ui.components.TaktPrimaryButton
import com.kpyruy.takt.core.ui.i18n.t
import kotlinx.coroutines.*
import java.io.OutputStream

internal enum class CardFormat(val label: String, val mime: String, val extension: String) {
    PNG("PNG", "image/png", "png"),
    WEBP("WebP", "image/webp", "webp"),
    JPEG("JPEG", "image/jpeg", "jpg");

    @Suppress("DEPRECATION")
    fun encode(image: Bitmap, output: OutputStream) {
        val codec = when (this) {
            PNG -> Bitmap.CompressFormat.PNG
            WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP
            JPEG -> Bitmap.CompressFormat.JPEG
        }
        check(image.compress(codec, if (this == JPEG) 96 else 100, output))
    }
}

@Composable
internal fun SemesterCardExport(report: SemesterReport, style: Int) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf<Uri?>(null) }
    var format by rememberSaveable { mutableStateOf(CardFormat.PNG) }
    fun notifyResult(success: Boolean) {
        val message = if (success) UiKey.TEXT_SAVED else UiKey.TEXT_COULD_NOT_OPEN_OR_SAVE_THE_DOCUMENT_TRY_AGAIN
        Toast.makeText(context, t(message), Toast.LENGTH_SHORT).show()
    }
    val launchers = CardFormat.entries.map { option ->
        val contract = remember { ActivityResultContracts.CreateDocument(option.mime) }
        rememberLauncherForActivityResult(contract) { uri ->
            if (uri != null) {
                format = option
                destination = uri
            }
        }
    }
    Box {
        TaktPrimaryButton({ expanded = true }, Modifier.fillMaxWidth().testTag("report-save"), enabled = destination == null) {
            Icon(Icons.Outlined.Download, null)
            Spacer(Modifier.width(8.dp))
            Text(t(if (destination == null) UiKey.REPORT_SAVE_CARD else UiKey.TEXT_SAVING))
        }
        TaktChoiceMenu(expanded, { expanded = false }) {
            CardFormat.entries.forEachIndexed { index, option ->
                TaktChoiceMenuItem(text = { Text(option.label) }, onClick = {
                    expanded = false
                    try {
                        launchers[index].launch("Takt-${report.term.number}.${option.extension}")
                    } catch (_: RuntimeException) {
                        notifyResult(false)
                    }
                }, modifier = Modifier.testTag("report-save-${option.name.lowercase()}"))
            }
        }
        destination?.let { uri ->
            RenderSemesterCard(report, style, format, open = {
                check(uri.scheme == "content")
                checkNotNull(context.contentResolver.openOutputStream(uri))
            }) { success ->
                destination = null
                notifyResult(success)
            }
        }
    }
}

@Composable
internal fun BoxScope.RenderSemesterCard(report: SemesterReport, style: Int, format: CardFormat,
    open: () -> OutputStream, onComplete: (Boolean) -> Unit) {
    val layer = rememberGraphicsLayer()
    val recorded = remember { CompletableDeferred<Unit>() }
    // Render once at 1440 px, independent of screen density, scroll clipping and the live tilt.
    CompositionLocalProvider(LocalDensity provides Density(4f)) {
        SemesterCardFace(report, style, semesterMetals[style % 4], Modifier.matchParentSize()
            .wrapContentSize(Alignment.TopStart, unbounded = true).requiredWidth(360.dp)
            .clearAndSetSemantics {}.drawWithContent {
                if (!recorded.isCompleted) {
                    try {
                        layer.record {
                            if (format == CardFormat.JPEG) drawRect(Color(0xFF090F1B))
                            this@drawWithContent.drawContent()
                        }
                        recorded.complete(Unit)
                    } catch (failure: RuntimeException) {
                        recorded.completeExceptionally(failure)
                    }
                }
            })
    }
    LaunchedEffect(layer) {
        val success = try {
            recorded.await()
            val image = layer.toImageBitmap().asAndroidBitmap()
            withContext(Dispatchers.IO) { open().use { format.encode(image, it) } }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        withContext(Dispatchers.Main.immediate) { onComplete(success) }
    }
}
