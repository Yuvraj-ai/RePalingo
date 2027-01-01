package com.dailypaper.app.data.local

import android.content.Context
import java.io.File

class PdfStorage(context: Context) {
    private val dir = File(context.filesDir, "pdfs").apply { mkdirs() }

    fun pdfFileFor(arxivId: String): File {
        val safeName = arxivId.replace("/", "_")
        return File(dir, "$safeName.pdf")
    }

    fun hasPdf(arxivId: String): Boolean {
        val file = pdfFileFor(arxivId)
        return file.exists() && file.length() > 1024L
    }

    fun deletePdf(arxivId: String?) {
        if (arxivId.isNullOrBlank()) return
        val file = pdfFileFor(arxivId)
        if (file.exists()) {
            file.delete()
        }
    }

    fun deleteAllExcept(keepArxivId: String?) {
        val keepName = keepArxivId?.replace("/", "_")?.let { "$it.pdf" }
        dir.listFiles()?.forEach { file ->
            if (file.name != keepName) {
                file.delete()
            }
        }
    }
}
