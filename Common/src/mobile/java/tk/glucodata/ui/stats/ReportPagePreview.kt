package tk.glucodata.ui.stats

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import tk.glucodata.R

@Composable
internal fun ReportPagePreview(request: StatsExportRequest?, resolve: suspend (StatsExportRequest) -> StatsUiState) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }, enabled = expanded || request != null) {
        Text(stringResource(if (expanded) R.string.report_page_hide else R.string.report_page_preview))
    }
    if (!expanded || request == null) return

    val context = LocalContext.current
    var image by remember(request) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request) {
        delay(400)
        try {
            val state = resolve(request)
            image = withContext(Dispatchers.IO) {
                val file = File.createTempFile("agp-preview-", ".pdf", context.cacheDir)
                try {
                    StatsReportExporter.exportComprehensivePdf(context, Uri.fromFile(file), state,
                        request.reportDays, request.patientInfo, request.options).getOrThrow()
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            renderer.openPage(0).use { page ->
                                val width = 720
                                Bitmap.createBitmap(width, width * page.height / page.width, Bitmap.Config.ARGB_8888).apply {
                                    eraseColor(android.graphics.Color.WHITE)
                                    page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        }
                    }
                } finally {
                    file.delete()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val page = image
    when {
        failed -> Text(stringResource(R.string.report_page_failed))
        page == null -> CircularProgressIndicator()
        else -> Image(page.asImageBitmap(), stringResource(R.string.report_page_preview),
            Modifier.fillMaxWidth().heightIn(max = 420.dp))
    }
}
