package com.rush.flashcards.data.importer

import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Page-at-a-time PDF conversion. Complex pages remain exact page images with extracted text alongside. */
object PdfNoteConversionEngine {
    private data class TextLine(val text: String, val bounds: RectF)

    suspend fun convert(
        pdfFile: File,
        saveFallbackImage: suspend (Bitmap) -> NoteBlock?,
        onProgress: suspend (completedPages: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): NoteRichDocument = withContext(Dispatchers.IO) {
        require(pdfFile.isFile && pdfFile.exists()) { "The PDF attachment is missing." }
        val descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (error: Throwable) {
            descriptor.close()
            throw IllegalArgumentException("RUSH could not read this PDF. It may be encrypted or damaged.", error)
        }
        val result = mutableListOf<NoteBlock>()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val pageCount = renderer.pageCount
            for (pageIndex in 0 until pageCount) {
                val page = renderer.openPage(pageIndex)
                var pageBitmap: Bitmap? = null
                try {
                    val pageWidth = page.width
                    val pageHeight = page.height
                    val vectorLines = extractLines(page)
                    val hasImages = pageContainsImages(page)
                    val usedOcr = vectorLines.isEmpty()
                    val lines = if (usedOcr) {
                        pageBitmap = renderPage(page)
                        runCatching { recognizeLines(pageBitmap!!, pageWidth, pageHeight, recognizer) }
                            .getOrDefault(emptyList())
                    } else vectorLines
                    val complexLayout = usedOcr || hasImages || hasMultipleColumns(lines, pageWidth)
                    if (complexLayout) {
                        if (pageBitmap == null) pageBitmap = renderPage(page)
                        val image = saveFallbackImage(pageBitmap!!)
                        if (image != null) result.add(image)
                    }
                    result.add(NoteBlock(type = NoteBlockType.HEADING, text = "Page ${pageIndex + 1}", headingLevel = 3))
                    if (lines.isEmpty()) {
                        result.add(
                            NoteBlock(
                                type = NoteBlockType.PARAGRAPH,
                                text = "No readable text was detected on this page. The exact page image is preserved."
                            )
                        )
                    } else {
                        result.addAll(toRichBlocks(lines, pageWidth))
                    }
                } finally {
                    pageBitmap?.recycle()
                    page.close()
                }
                onProgress(pageIndex + 1, pageCount)
            }
        } finally {
            recognizer.close()
            renderer.close()
            descriptor.close()
        }
        NoteRichDocument(blocks = result.ifEmpty { listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = "This PDF contains no pages.")) })
    }

    private suspend fun recognizeLines(
        bitmap: Bitmap,
        pageWidth: Int,
        pageHeight: Int,
        recognizer: com.google.mlkit.vision.text.TextRecognizer
    ): List<TextLine> = suspendCancellableCoroutine { continuation ->
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val scaleX = pageWidth.toFloat() / bitmap.width.coerceAtLeast(1)
                val scaleY = pageHeight.toFloat() / bitmap.height.coerceAtLeast(1)
                val lines = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                    val bounds = line.boundingBox ?: return@mapNotNull null
                    TextLine(
                        line.text.trim(),
                        RectF(bounds.left * scaleX, bounds.top * scaleY, bounds.right * scaleX, bounds.bottom * scaleY)
                    )
                }.sortedWith(compareBy<TextLine> { it.bounds.centerY() }.thenBy { it.bounds.left })
                if (continuation.isActive) continuation.resume(lines)
            }
            .addOnFailureListener { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
    }

    private fun extractLines(page: PdfRenderer.Page): List<TextLine> {
        if (Build.VERSION.SDK_INT < 35) return emptyList()
        return runCatching {
            val contents = page.javaClass.getMethod("getTextContents").invoke(page) as? List<*> ?: return emptyList()
            contents.mapNotNull { item ->
                if (item == null) return@mapNotNull null
                val text = item.javaClass.getMethod("getText").invoke(item) as? String
                val bounds = item.javaClass.getMethod("getBounds").invoke(item) as? List<*>
                val rect = bounds?.filterIsInstance<RectF>()?.firstOrNull()
                if (text.isNullOrBlank() || rect == null) null else TextLine(text.trim(), RectF(rect))
            }.sortedWith(compareBy<TextLine> { it.bounds.centerY() }.thenBy { it.bounds.left })
        }.getOrDefault(emptyList())
    }

    private fun pageContainsImages(page: PdfRenderer.Page): Boolean {
        if (Build.VERSION.SDK_INT < 35) return false
        return runCatching {
            val images = page.javaClass.getMethod("getImageContents").invoke(page) as? List<*>
            images?.isNotEmpty() == true
        }.getOrDefault(false)
    }

    private fun hasMultipleColumns(lines: List<TextLine>, pageWidth: Int): Boolean {
        if (lines.size < 6 || pageWidth <= 0) return false
        val starts = lines.map { it.bounds.left }.sorted()
        val split = starts.zipWithNext().maxByOrNull { it.second - it.first } ?: return false
        val gap = split.second - split.first
        if (gap < pageWidth * 0.18f) return false
        val left = starts.count { it <= split.first }
        val right = starts.size - left
        return left >= 3 && right >= 3
    }

    private fun toRichBlocks(lines: List<TextLine>, pageWidth: Int): List<NoteBlock> {
        if (lines.isEmpty()) return emptyList()
        val medianHeight = lines.map { it.bounds.height().coerceAtLeast(1f) }.sorted()
            .let { it[it.size / 2] }
        val paragraphs = mutableListOf<MutableList<TextLine>>()
        lines.forEach { line ->
            val current = paragraphs.lastOrNull()
            val previous = current?.lastOrNull()
            if (previous == null || line.bounds.top - previous.bounds.bottom > medianHeight * 1.65f) {
                paragraphs.add(mutableListOf(line))
            } else {
                current.add(line)
            }
        }
        return paragraphs.mapNotNull { paragraph ->
            val text = paragraph.joinToString(" ") { it.text }.trim()
            if (text.isBlank()) return@mapNotNull null
            val lineHeight = paragraph.map { it.bounds.height() }.average().toFloat()
            val isHeading = text.length < 100 &&
                (lineHeight > medianHeight * 1.35f || text == text.uppercase() && text.any { it.isLetter() })
            val bullet = Regex("^[-•▪◦*]\\s+(.+)$").matchEntire(text)
            val numbered = Regex("^\\d+[.)]\\s+(.+)$").matchEntire(text)
            val type = when {
                isHeading -> NoteBlockType.HEADING
                bullet != null -> NoteBlockType.BULLET_LIST
                numbered != null -> NoteBlockType.NUMBERED_LIST
                else -> NoteBlockType.PARAGRAPH
            }
            val content = bullet?.groupValues?.get(1) ?: numbered?.groupValues?.get(1) ?: text
            val averageCenter = paragraph.map { it.bounds.centerX() }.average().toFloat()
            val averageRight = paragraph.map { it.bounds.right }.average().toFloat()
            val centerAligned = abs(averageCenter - pageWidth / 2f) <= pageWidth * 0.08f
            val rightAligned = averageRight >= pageWidth * 0.86f && !centerAligned
            NoteBlock(
                type = type,
                headingLevel = if (isHeading && lineHeight > medianHeight * 1.65f) 1 else 2,
                text = content,
                align = when {
                    centerAligned -> NoteTextAlign.CENTER
                    rightAligned -> NoteTextAlign.RIGHT
                    else -> NoteTextAlign.LEFT
                }
            )
        }
    }

    private fun renderPage(page: PdfRenderer.Page): Bitmap {
        val maxWidth = 1600
        val width = page.width.coerceAtMost(maxWidth).coerceAtLeast(1)
        val height = (page.height.toFloat() * width / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 3600)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }
}
