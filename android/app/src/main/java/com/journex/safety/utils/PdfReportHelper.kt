package com.journex.safety.utils

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Environment
import com.journex.safety.data.repository.DecryptedIncidentLog
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates a timestamped PDF evidence report from decrypted Incident Journal entries
 * using Android's built-in PdfDocument API (zero external/paid libraries).
 */
object PdfReportHelper {

    fun exportIncidentJournalPdf(
        context: Context,
        travelerName: String,
        incidents: List<DecryptedIncidentLog>
    ): Result<File> {
        return try {
            val doc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            var page = doc.startPage(pageInfo)
            var canvas = page.canvas

            val titlePaint = Paint().apply {
                color = Color.rgb(94, 53, 177)
                textSize = 18f
                isFakeBoldText = true
            }
            val headerPaint = Paint().apply {
                color = Color.BLACK
                textSize = 12f
                isFakeBoldText = true
            }
            val bodyPaint = Paint().apply {
                color = Color.DKGRAY
                textSize = 11f
            }

            val dateFmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
            var y = 50f

            canvas.drawText("JOURNEX Safety Incident Evidence Report", 40f, y, titlePaint)
            y += 24f
            canvas.drawText("Traveler: ${travelerName.ifBlank { "JOURNEX User" }}", 40f, y, bodyPaint)
            y += 16f
            canvas.drawText("Generated: ${dateFmt.format(Date())}", 40f, y, bodyPaint)
            y += 28f

            if (incidents.isEmpty()) {
                canvas.drawText("No incident logs recorded.", 40f, y, bodyPaint)
            } else {
                incidents.forEachIndexed { idx, item ->
                    if (y > 760f) {
                        doc.finishPage(page)
                        page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, doc.pages.size + 1).create())
                        canvas = page.canvas
                        y = 50f
                    }
                    canvas.drawText("${idx + 1}. ${item.title} [${item.category}]", 40f, y, headerPaint)
                    y += 16f
                    canvas.drawText("Time: ${dateFmt.format(Date(item.timestamp))}", 52f, y, bodyPaint)
                    y += 15f
                    val desc = item.decryptedNotes.take(90)
                    canvas.drawText("Details: $desc", 52f, y, bodyPaint)
                    y += 24f
                }
            }

            doc.finishPage(page)

            val docsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
            if (!docsDir.exists()) docsDir.mkdirs()
            val outFile = File(docsDir, "JOURNEX_Safety_Report_${System.currentTimeMillis()}.pdf")
            FileOutputStream(outFile).use { fos ->
                doc.writeTo(fos)
            }
            doc.close()
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
