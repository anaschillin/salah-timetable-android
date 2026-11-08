package io.github.anaschillin.salah.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.github.anaschillin.salah.core.UnrecognisedTimetable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Extract locally; does not persist the PDF or use the network. */
object PdfTextExtractor {
    const val MAX_PDF_BYTES = 4 * 1024 * 1024
    const val MAX_PAGES = 16
    private const val MAX_TEXT_BYTES = 256 * 1024

    fun readSelectedPdf(context: Context, uri: Uri): ByteArray {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw UnrecognisedTimetable("Cannot open the selected document")
        return stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                if (out.size() + count > MAX_PDF_BYTES) throw UnrecognisedTimetable("PDF exceeds the 4 MiB limit")
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
    }

    fun extract(context: Context, bytes: ByteArray): List<String> {
        if (bytes.size < 5 || !bytes.copyOfRange(0, 5).contentEquals("%PDF-".toByteArray(Charsets.US_ASCII))) {
            throw UnrecognisedTimetable("The selected file does not have a PDF header")
        }
        PDFBoxResourceLoader.init(context.applicationContext)
        return PDDocument.load(ByteArrayInputStream(bytes)).use { document ->
            if (document.isEncrypted) throw UnrecognisedTimetable("Encrypted PDFs are not supported")
            if (document.numberOfPages !in 1..MAX_PAGES) throw UnrecognisedTimetable("PDF must have 1–16 pages")
            // Preserve source stream order for inspected Nuneaton 2026 multi-line
            // headings. Positional sorting interleaves these column labels.
            val stripper = PDFTextStripper().apply { sortByPosition = false }
            val extracted = ArrayList<String>(document.numberOfPages)
            var total = 0
            for (page in 1..document.numberOfPages) {
                stripper.startPage = page
                stripper.endPage = page
                val text = stripper.getText(document)
                if (text.isBlank()) throw UnrecognisedTimetable("Page $page is scanned or has no selectable text")
                total += text.toByteArray(Charsets.UTF_8).size
                if (total > MAX_TEXT_BYTES) throw UnrecognisedTimetable("Extracted text exceeds the 256 KiB limit")
                extracted.add(text)
            }
            extracted
        }
    }
}
