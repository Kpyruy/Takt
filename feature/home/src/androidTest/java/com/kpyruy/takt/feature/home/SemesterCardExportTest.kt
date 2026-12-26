package com.kpyruy.takt.feature.home

import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.kpyruy.takt.core.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference

class SemesterCardExportTest {
    @get:Rule val compose = createComposeRule()

    @Test fun png() = checkCard(CardFormat.PNG)
    @Test fun webp() = checkCard(CardFormat.WEBP)
    @Test fun jpeg() = checkCard(CardFormat.JPEG)

    @Test fun failedWriteIsReported() {
        assertFalse(render(CardFormat.PNG) { throw IOException("Storage unavailable") })
    }

    private fun checkCard(format: CardFormat) {
        val output = ByteArrayOutputStream()
        assertTrue(render(format) {
            assertNotSame(Looper.getMainLooper(), Looper.myLooper())
            output
        })
        val bytes = output.toByteArray()
        val options = BitmapFactory.Options()
        val image = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
        assertEquals(format.mime, options.outMimeType)
        assertEquals(1440, image.width)
        assertTrue(image.height > image.width)
        assertEquals(if (format == CardFormat.JPEG) 255 else 0, Color.alpha(image.getPixel(0, 0)))
        // Both horizontal edges should contain the bright metal frame, even in a short viewport.
        assertTrue(Color.red(image.getPixel(image.width / 2, 4)) > 100)
        assertTrue(Color.red(image.getPixel(image.width / 2, image.height - 5)) > 100)
    }

    private fun render(format: CardFormat, open: () -> OutputStream): Boolean {
        val term = ReportTerm(3, null, emptyList(), ReportStage.FINAL, true)
        val report = SemesterReport(term, listOf(LessonTotals(12, 1, attendedMinutes = 1080)), emptyList())
        val result = AtomicReference<Boolean>()
        compose.setContent {
            Box(Modifier.size(176.dp, 52.dp)) {
                RenderSemesterCard(report, 0, format, open, result::set)
            }
        }
        compose.waitUntil(10_000) { result.get() != null }
        return result.get()
    }
}
