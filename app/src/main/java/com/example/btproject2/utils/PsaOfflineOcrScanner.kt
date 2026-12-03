package com.example.btproject2.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import com.example.btproject2.engine.PsaBirthCertificateEngine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 100% On-Device / Offline PSA Birth Certificate Scanner powered by Google ML Kit Text Recognition
 * and Android's native [PdfRenderer].
 *
 * Real PSA SECPA Hardening:
 * - Always creates an independent thumbnail copy (never shares the recycled OCR bitmap instance on small <720px photos!).
 * - Gently upscales small PSA SECPA downloads (<1100px wide) 2x before OCR so tiny 1965/2018 typewriter fonts
 *   are dramatically clearer for ML Kit to read.
 * - Reconstructs horizontal boxed rows using ML Kit line bounding boxes (merging columns on the same visual row)
 *   so real multi-column PSA Form 102 tables ("X 2 Female", "18 DECEMBER 1965", "BRGY. PALIGAWAN BALETE BATANGAS")
 *   parse accurately.
 */
object PsaOfflineOcrScanner {

    enum class QualityFailureReason {
        NONE,
        UNREADABLE_FILE,
        LOW_RESOLUTION,
        TOO_DARK,
        TOO_BLURRY
    }

    data class PhotoQualityReport(
        val isAcceptable: Boolean,
        val reason: QualityFailureReason = QualityFailureReason.NONE,
        val sharpnessScore: Double = 0.0,
        val brightnessScore: Double = 0.0,
        val plainReason: String = ""
    )

    sealed class ScanExecutionResult {
        data class QualityFailed(
            val quality: PhotoQualityReport,
            val previewThumbnail: Bitmap?
        ) : ScanExecutionResult()

        data class Completed(
            val parsed: PsaBirthCertificateEngine.ParsedBirthCertificate,
            val rawText: String,
            val quality: PhotoQualityReport,
            val previewThumbnail: Bitmap?
        ) : ScanExecutionResult()

        data class Error(val message: String) : ScanExecutionResult()
    }

    private val workerExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun scanUriOffline(
        context: Context,
        uri: Uri,
        onStageChanged: (stage: Int, thumbnail: Bitmap?) -> Unit,
        onComplete: (ScanExecutionResult) -> Unit
    ) {
        val appContext = context.applicationContext
        workerExecutor.execute {
            var fullBitmap: Bitmap? = null
            var ocrBitmap: Bitmap? = null
            var previewThumb: Bitmap? = null
            try {
                val isPdf = isPdfUri(appContext, uri)
                fullBitmap = if (isPdf) {
                    renderPdfFirstPage(appContext, uri)
                } else {
                    decodeScaledImage(appContext, uri, maxDim = 2000)
                }

                if (fullBitmap == null) {
                    mainHandler.post {
                        onComplete(
                            ScanExecutionResult.QualityFailed(
                                quality = PhotoQualityReport(
                                    isAcceptable = false,
                                    reason = QualityFailureReason.UNREADABLE_FILE,
                                    plainReason = "Could not open that photo or PDF. Try taking a fresh photo or picking a clear image."
                                ),
                                previewThumbnail = null
                            )
                        )
                    }
                    return@execute
                }

                // Always create an INDEPENDENT preview thumbnail copy so recycling fullBitmap never invalidates previewThumb!
                previewThumb = createIndependentPreviewCopy(fullBitmap, maxDim = 1080)
                mainHandler.post { onStageChanged(1, previewThumb) }

                // Step 1: Real Photo Clarity & Brightness Guard (skip blur check on crisp vector PDFs)
                val quality = if (isPdf) {
                    PhotoQualityReport(isAcceptable = true, sharpnessScore = 999.0, brightnessScore = 220.0)
                } else {
                    assessBitmapQuality(fullBitmap)
                }

                if (!quality.isAcceptable) {
                    fullBitmap.recycle()
                    mainHandler.post {
                        onComplete(ScanExecutionResult.QualityFailed(quality, previewThumb))
                    }
                    return@execute
                }

                mainHandler.post { onStageChanged(2, previewThumb) }

                // Gently upscale small SECPA scans (< 1100px wide) 2x so tiny typewriter fonts read cleanly in ML Kit
                ocrBitmap = if (fullBitmap.width in 280..1099 && fullBitmap.height <= 1600) {
                    Bitmap.createScaledBitmap(fullBitmap, fullBitmap.width * 2, fullBitmap.height * 2, true)
                } else {
                    fullBitmap
                }
                if (ocrBitmap !== fullBitmap) {
                    fullBitmap.recycle()
                    fullBitmap = null
                }

                val inputImage = InputImage.fromBitmap(ocrBitmap, 0)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

                val bitmapToClean = ocrBitmap
                val ocrWidth = bitmapToClean.width
                val ocrHeight = bitmapToClean.height
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val rawText = buildBoxedReadingOrderText(visionText, ocrWidth, ocrHeight)
                        if (!bitmapToClean.isRecycled) bitmapToClean.recycle()
                        mainHandler.post { onStageChanged(3, previewThumb) }

                        workerExecutor.execute {
                            val parsed = PsaBirthCertificateEngine.parseOcrText(rawText)
                            mainHandler.post {
                                onComplete(
                                    ScanExecutionResult.Completed(
                                        parsed = parsed,
                                        rawText = rawText,
                                        quality = quality,
                                        previewThumbnail = previewThumb
                                    )
                                )
                            }
                        }
                    }
                    .addOnFailureListener { err ->
                        if (!bitmapToClean.isRecycled) bitmapToClean.recycle()
                        mainHandler.post {
                            onComplete(
                                ScanExecutionResult.Error(
                                    err.localizedMessage ?: "Offline text reader could not process this photo."
                                )
                            )
                        }
                    }
            } catch (e: Exception) {
                fullBitmap?.takeIf { !it.isRecycled }?.recycle()
                ocrBitmap?.takeIf { !it.isRecycled }?.recycle()
                mainHandler.post {
                    onComplete(
                        ScanExecutionResult.Error(
                            e.localizedMessage ?: "Unable to read the selected file offline."
                        )
                    )
                }
            }
        }
    }

    fun assessBitmapQuality(bitmap: Bitmap): PhotoQualityReport {
        val minSide = min(bitmap.width, bitmap.height)
        if (minSide < 280) {
            return PhotoQualityReport(
                isAcceptable = false,
                reason = QualityFailureReason.LOW_RESOLUTION,
                plainReason = "This photo is too small to read fine birth-certificate print. Move closer or pick a sharper copy."
            )
        }

        val probeW = 240
        val probeH = ((bitmap.height.toFloat() / bitmap.width.toFloat()) * probeW).toInt().coerceIn(120, 360)
        val probe = Bitmap.createScaledBitmap(bitmap, probeW, probeH, true)
        val pixels = IntArray(probeW * probeH)
        probe.getPixels(pixels, 0, probeW, 0, 0, probeW, probeH)
        if (probe !== bitmap) probe.recycle()

        val luma = DoubleArray(pixels.size)
        var lumaSum = 0.0
        for (i in pixels.indices) {
            val c = pixels[i]
            val y = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
            luma[i] = y
            lumaSum += y
        }
        val avgBrightness = lumaSum / pixels.size

        if (avgBrightness < 42.0) {
            return PhotoQualityReport(
                isAcceptable = false,
                reason = QualityFailureReason.TOO_DARK,
                brightnessScore = avgBrightness,
                plainReason = "The photo is too dark to read clearly. Move to brighter lighting and hold steady, or enter details manually."
            )
        }

        var lapSum = 0.0
        var lapSqSum = 0.0
        var count = 0
        for (y in 1 until probeH - 1) {
            val rowOffset = y * probeW
            for (x in 1 until probeW - 1) {
                val idx = rowOffset + x
                val lap = 4.0 * luma[idx] - luma[idx - 1] - luma[idx + 1] - luma[idx - probeW] - luma[idx + probeW]
                lapSum += lap
                lapSqSum += lap * lap
                count++
            }
        }
        val meanLap = if (count > 0) lapSum / count else 0.0
        val variance = if (count > 0) (lapSqSum / count) - (meanLap * meanLap) else 0.0

        if (variance < 38.0) {
            return PhotoQualityReport(
                isAcceptable = false,
                reason = QualityFailureReason.TOO_BLURRY,
                sharpnessScore = variance,
                brightnessScore = avgBrightness,
                plainReason = "Photo is too blurry or out of focus. Move to brighter light and hold steady so the printed words are sharp, or enter Form 102 details manually."
            )
        }

        return PhotoQualityReport(
            isAcceptable = true,
            reason = QualityFailureReason.NONE,
            sharpnessScore = variance,
            brightnessScore = avgBrightness
        )
    }

    /**
     * Groups ML Kit OCR lines sitting on the same visual horizontal row (left-to-right),
     * reconstructing real multi-column PSA Form 102 rows like:
     *   "18   DECEMBER   1965"
     *   "X 2 Female"
     *   "BRGY. PALIGAWAN   BALETE   BATANGAS"
     */
    private fun buildBoxedReadingOrderText(
        visionText: com.google.mlkit.vision.text.Text,
        imageWidth: Int,
        imageHeight: Int
    ): String {
        val rawLines = visionText.textBlocks.flatMap { it.lines }
        val fullUpper = rawLines.joinToString("\n") { it.text }.uppercase()
        val looksLikeBoxedForm102 = fullUpper.contains("CERTIFICATE OF LIVE BIRTH") ||
            fullUpper.contains("REMARKS/ANNOTATION") ||
            fullUpper.contains("OCRG USE ONLY") ||
            fullUpper.contains("TO BE FILLED UP")

        val positioned = rawLines
            .mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                val txt = line.text.trim()
                if (txt.isEmpty()) return@mapNotNull null
                // On real boxed PSA Form 102 sheets, the right ~30% column below the Registry No. header
                // contains "For OCRG USE ONLY: Population Reference No." and numeric coding boxes (41, 45, 50...)
                // which sit horizontally beside Item 1 (NAME) and must never bleed into child/parent name rows!
                val inOcrgRightSidebar = looksLikeBoxedForm102 &&
                    imageWidth > 0 && imageHeight > 0 &&
                    box.left > (imageWidth * 0.65f) &&
                    box.top > (imageHeight * 0.19f) &&
                    box.top < (imageHeight * 0.86f)
                if (inOcrgRightSidebar) return@mapNotNull null
                Triple(txt, box, box.centerY())
            }
            .sortedBy { it.third }

        if (positioned.isEmpty()) return visionText.text

        val rows = mutableListOf<MutableList<Triple<String, android.graphics.Rect, Int>>>()
        for (item in positioned) {
            val itemHeight = item.second.height().coerceAtLeast(10)
            val matchingRow = rows.lastOrNull()?.let { lastRow ->
                val rowAvgY = lastRow.map { it.third }.average()
                val rowAvgH = lastRow.map { it.second.height().coerceAtLeast(10) }.average()
                val tolerance = max(itemHeight, rowAvgH.toInt()) * 0.62
                if (abs(item.third - rowAvgY) <= tolerance) lastRow else null
            }
            if (matchingRow != null) {
                matchingRow.add(item)
            } else {
                rows.add(mutableListOf(item))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.second.left }.joinToString(" ") { it.first }
        }
    }

    private fun isPdfUri(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        if (mime.contains("pdf")) return true
        var name = ""
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) name = c.getString(idx).orEmpty()
        }
        return name.lowercase().endsWith(".pdf") || uri.toString().lowercase().endsWith(".pdf")
    }

    private fun renderPdfFirstPage(context: Context, uri: Uri): Bitmap? {
        return try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val scale = (1600f / max(page.width, page.height).coerceAtLeast(1)).coerceIn(1.2f, 2.5f)
                        val w = (page.width * scale).toInt().coerceAtLeast(400)
                        val h = (page.height * scale).toInt().coerceAtLeast(400)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeScaledImage(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        var w = boundsOpts.outWidth
        var h = boundsOpts.outHeight
        while (max(w, h) > maxDim * 2) {
            w /= 2
            h /= 2
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val rotated = applyExifOrientationIfNeeded(context, uri, decoded)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun applyExifOrientationIfNeeded(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        return try {
            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees == 0f) return bitmap
            val matrix = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Exception) {
            bitmap
        }
    }

    private fun createIndependentPreviewCopy(source: Bitmap, maxDim: Int): Bitmap {
        val longest = max(source.width, source.height).coerceAtLeast(1)
        return if (longest > maxDim) {
            val scale = maxDim.toFloat() / longest.toFloat()
            val w = (source.width * scale).toInt().coerceAtLeast(1)
            val h = (source.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, w, h, true)
        } else {
            // CRITICAL: Always allocate an independent copy when scale == 1f so recycling source never breaks the preview!
            source.copy(source.config ?: Bitmap.Config.ARGB_8888, false)
        }
    }
}
