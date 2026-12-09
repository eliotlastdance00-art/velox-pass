package tm.veloxpass.feature.tickets

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

internal object TicketsPdfHelper {
    /**
     * A downloaded ticket must survive a low-storage cleanup: a gate needs it
     * offline hours later. `cacheDir` can be evicted by the system at any moment,
     * so the file lives in `filesDir`. Older builds wrote to `cacheDir`, and the
     * first lookup moves a still-valid file across instead of re-downloading it.
     */
    fun pdfCacheFile(context: Context, ticketId: String): File {
        val safeId = ticketId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val durable = File(File(context.filesDir, "tickets").apply { mkdirs() }, "ticket_$safeId.pdf")
        if (!durable.exists()) {
            val legacy = File(File(context.cacheDir, "pdfs"), "ticket_$safeId.pdf")
            if (legacy.exists() && legacy.length() > 0L) {
                runCatching { legacy.copyTo(durable, overwrite = true) }
            }
        }
        return durable
    }

    /** Removes every stored ticket file (used by "clear my data"). */
    fun clearAll(context: Context) {
        runCatching { File(context.filesDir, "tickets").deleteRecursively() }
        runCatching { File(context.cacheDir, "pdfs").deleteRecursively() }
    }

    fun renderPdfPages(file: File): List<Bitmap> {
        val pages = mutableListOf<Bitmap>()
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = renderer.pageCount.coerceAtMost(8)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = 2
                        val w = (page.width * scale).coerceIn(400, 1800)
                        val h = (page.height * scale).coerceIn(500, 2600)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        pages.add(bmp)
                    }
                }
            }
        }
        return pages
    }

    fun sharePdf(context: Context, file: File, subject: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, subject))
    }

    fun saveToDownloads(context: Context, file: File, fileName: String): Result<String> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VeloxPass")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Cannot create MediaStore item")
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Cannot open output stream")
            fileName
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val dest = File(dir, fileName)
            file.copyTo(dest, overwrite = true)
            dest.absolutePath
        }
    }
}
