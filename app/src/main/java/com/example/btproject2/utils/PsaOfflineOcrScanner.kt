package com.example.btproject2.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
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
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 100% On-Device / Offline PSA Birth Certificate Scanner powered by Google ML Kit Text Recognition
 * and Android's native [PdfRenderer].
 *
 * Real Philippine PSA SECPA Hardening (1965 / 1993 / 2007 / 2016+ Editions):
 * - Always creates an independent thumbnail copy (never shares the recycled OCR bitmap instance).
 * - Upscales small PSA SECPA downloads (<1400px wide) so tiny printed/typewriter fonts read clearly.
 * - Preserves modern Form 102 full-width Item 1 Last Name boxes (never blindly clips right 35% of page;
 *   only removes verified OCRG numeric coding noise).
 * - Automatic Two-Pass Offline OCR: if Pass 1 detects a Form 102 with faint/unreadable Item 1 Name
 *   (or missing Sex/Birth Date), automatically crops the Item 1–4 top identity strip, upscales 2.4x,
 *   applies SECPA background-pattern ink-boost contrast enhancement, and runs a focused second ML Kit
 *   pass to read fine print reliably offline.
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
                    decodeScaledImage(appContext, uri, maxDim = 2400)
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

                // Upscale smaller SECPA photos (<1400px wide) so tiny Form 102 print is sharp for ML Kit
                val longest = max(fullBitmap.width, fullBitmap.height)
                ocrBitmap = if (fullBitmap.width in 280..1399 && longest <= 2000) {
                    val scale = min(2.0f, 2400f / longest.coerceAtLeast(1).toFloat())
                    val targetW = (fullBitmap.width * scale).toInt().coerceAtLeast(fullBitmap.width)
                    val targetH = (fullBitmap.height * scale).toInt().coerceAtLeast(fullBitmap.height)
                    Bitmap.createScaledBitmap(fullBitmap, targetW, targetH, true)
                } else {
                    fullBitmap
                }
                if (ocrBitmap !== fullBitmap) {
                    fullBitmap.recycle()
                    fullBitmap = null
                }

                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val baseBitmap = ocrBitmap
                val ocrWidth = baseBitmap.width
                val ocrHeight = baseBitmap.height

                // Pass 1: Full-page offline ML Kit read
                recognizer.process(InputImage.fromBitmap(baseBitmap, 0))
                    .addOnSuccessListener { pass1VisionText ->
                        workerExecutor.execute {
                            try {
                                val pass1Text = buildBoxedReadingOrderText(pass1VisionText, ocrWidth, ocrHeight)
                                val pass1Parsed = PsaBirthCertificateEngine.parseOcrText(pass1Text)

                                val needsZoomedIdentityPass = pass1Parsed.isForm102Document &&
                                    !pass1Parsed.nameAppearsRedacted &&
                                    (!pass1Parsed.hasReadableCoreName() || pass1Parsed.birthDateIso.isBlank() || pass1Parsed.sex.isBlank() || pass1Parsed.childMiddleName.isBlank())

                                val needsFullEnhancedFallback = !pass1Parsed.isForm102Document &&
                                    pass1Parsed.wrongFormType.isEmpty()

                                when {
                                    needsZoomedIdentityPass -> {
                                        // Pass 2A: Automatic 2.8x Zoomed Crop on Item 1-4 Identity Strip
                                        // On 1993 forms with a right-side OCRG sidebar, crops 0..74% width to exclude sidebar noise;
                                        // on BReN SECPA full-page sheets whose inner Form 102 is shrunk inside wide borders, trims outer margins;
                                        // on 2007+ forms, keeps full 0..100% width so right-edge Last Names are never clipped.
                                        val hasOcrg = detectOcrgSidebar(pass1VisionText)
                                        val isBrenFallback = pass1Parsed.detectedMarkers.any { it.contains("BReN", ignoreCase = true) }
                                        val zoomedRawStrip = cropAndScaleIdentityStrip(
                                            source = baseBitmap,
                                            pass1VisionText = pass1VisionText,
                                            excludeOcrgSidebar = hasOcrg,
                                            trimOuterSecpaMargins = isBrenFallback
                                        )
                                        if (!baseBitmap.isRecycled) baseBitmap.recycle()

                                        if (zoomedRawStrip == null) {
                                            finishSuccessfully(pass1Parsed, pass1Text, quality, previewThumb, onStageChanged, onComplete)
                                            return@execute
                                        }

                                        // Variant 1: Clean unfiltered 2.8x RGB zoom (ML Kit excels on sharp natural color text)
                                        val rawW = zoomedRawStrip.width
                                        val rawH = zoomedRawStrip.height
                                        recognizer.process(InputImage.fromBitmap(zoomedRawStrip, 0))
                                            .addOnSuccessListener { rawZoomVision ->
                                                workerExecutor.execute {
                                                    val rawZoomText = buildBoxedReadingOrderText(rawZoomVision, rawW, rawH, isIdentityCrop = true)
                                                    val mergedRaw = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(pass1Parsed, rawZoomText)
                                                    val combinedRaw = "$pass1Text\n--- ZOOMED ITEM 1-4 (RAW 2.8X) ---\n$rawZoomText"

                                                    // Variant 2: If Name, Birth Date, or Sex is still missing/faint, run Green/Yellow SECPA Ink-Boost
                                                    val stillNeedsBoost = !mergedRaw.nameAppearsRedacted &&
                                                        (!mergedRaw.hasReadableCoreName() || mergedRaw.birthDateIso.isBlank() || mergedRaw.sex.isBlank())
                                                    if (stillNeedsBoost) {
                                                        val enhancedStrip = enhanceForSecpaOcr(zoomedRawStrip)
                                                        if (!zoomedRawStrip.isRecycled) zoomedRawStrip.recycle()
                                                        val enhW = enhancedStrip.width
                                                        val enhH = enhancedStrip.height
                                                        recognizer.process(InputImage.fromBitmap(enhancedStrip, 0))
                                                            .addOnSuccessListener { enhZoomVision ->
                                                                if (!enhancedStrip.isRecycled) enhancedStrip.recycle()
                                                                workerExecutor.execute {
                                                                    val enhZoomText = buildBoxedReadingOrderText(enhZoomVision, enhW, enhH, isIdentityCrop = true)
                                                                    val mergedFinal = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(mergedRaw, enhZoomText)
                                                                    finishSuccessfully(mergedFinal, "$combinedRaw\n--- ZOOMED ITEM 1-4 (SECPA BOOST) ---\n$enhZoomText", quality, previewThumb, onStageChanged, onComplete)
                                                                }
                                                            }
                                                            .addOnFailureListener {
                                                                if (!enhancedStrip.isRecycled) enhancedStrip.recycle()
                                                                finishSuccessfully(mergedRaw, combinedRaw, quality, previewThumb, onStageChanged, onComplete)
                                                            }
                                                    } else {
                                                        if (!zoomedRawStrip.isRecycled) zoomedRawStrip.recycle()
                                                        finishSuccessfully(mergedRaw, combinedRaw, quality, previewThumb, onStageChanged, onComplete)
                                                    }
                                                }
                                            }
                                            .addOnFailureListener {
                                                if (!zoomedRawStrip.isRecycled) zoomedRawStrip.recycle()
                                                finishSuccessfully(pass1Parsed, pass1Text, quality, previewThumb, onStageChanged, onComplete)
                                            }
                                    }

                                    needsFullEnhancedFallback -> {
                                        // Pass 2B: Full-page SECPA contrast ink-boost for very faint/yellowed certificates
                                        val enhancedFull = enhanceForSecpaOcr(baseBitmap)
                                        val enhW = enhancedFull.width
                                        val enhH = enhancedFull.height
                                        recognizer.process(InputImage.fromBitmap(enhancedFull, 0))
                                            .addOnSuccessListener { enhVisionText ->
                                                if (!enhancedFull.isRecycled) enhancedFull.recycle()
                                                workerExecutor.execute {
                                                    val enhText = buildBoxedReadingOrderText(enhVisionText, enhW, enhH)
                                                    val enhParsed = PsaBirthCertificateEngine.parseOcrText(enhText)
                                                    val chosen = if (enhParsed.isForm102Document || enhParsed.wrongFormType.isNotEmpty()) enhParsed else pass1Parsed
                                                    val chosenRaw = if (chosen === enhParsed) enhText else pass1Text

                                                    // If Pass 2B unlocked a genuine Form 102 / BReN sheet whose name is still faint,
                                                    // follow up with a zoomed inner identity strip pass on baseBitmap before finishing!
                                                    if (chosen.isForm102Document && !chosen.nameAppearsRedacted && !chosen.hasReadableCoreName()) {
                                                        val zoomedInner = cropAndScaleIdentityStrip(
                                                            source = baseBitmap,
                                                            pass1VisionText = enhVisionText,
                                                            excludeOcrgSidebar = detectOcrgSidebar(enhVisionText),
                                                            trimOuterSecpaMargins = true
                                                        )
                                                        if (!baseBitmap.isRecycled) baseBitmap.recycle()
                                                        if (zoomedInner != null) {
                                                            val zEnh = enhanceForSecpaOcr(zoomedInner)
                                                            if (!zoomedInner.isRecycled) zoomedInner.recycle()
                                                            val zW = zEnh.width
                                                            val zH = zEnh.height
                                                            recognizer.process(InputImage.fromBitmap(zEnh, 0))
                                                                .addOnSuccessListener { zVision ->
                                                                    if (!zEnh.isRecycled) zEnh.recycle()
                                                                    workerExecutor.execute {
                                                                        val zText = buildBoxedReadingOrderText(zVision, zW, zH, isIdentityCrop = true)
                                                                        val upgraded = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(chosen, zText)
                                                                        finishSuccessfully(upgraded, "$chosenRaw\n--- INNER ZOOM PASS ---\n$zText", quality, previewThumb, onStageChanged, onComplete)
                                                                    }
                                                                }
                                                                .addOnFailureListener {
                                                                    if (!zEnh.isRecycled) zEnh.recycle()
                                                                    finishSuccessfully(chosen, chosenRaw, quality, previewThumb, onStageChanged, onComplete)
                                                                }
                                                            return@execute
                                                        }
                                                    } else {
                                                        if (!baseBitmap.isRecycled) baseBitmap.recycle()
                                                    }
                                                    finishSuccessfully(chosen, chosenRaw, quality, previewThumb, onStageChanged, onComplete)
                                                }
                                            }
                                            .addOnFailureListener {
                                                if (!enhancedFull.isRecycled) enhancedFull.recycle()
                                                if (!baseBitmap.isRecycled) baseBitmap.recycle()
                                                finishSuccessfully(pass1Parsed, pass1Text, quality, previewThumb, onStageChanged, onComplete)
                                            }
                                    }

                                    else -> {
                                        if (!baseBitmap.isRecycled) baseBitmap.recycle()
                                        finishSuccessfully(pass1Parsed, pass1Text, quality, previewThumb, onStageChanged, onComplete)
                                    }
                                }
                            } catch (e: Exception) {
                                if (!baseBitmap.isRecycled) baseBitmap.recycle()
                                mainHandler.post {
                                    onComplete(
                                        ScanExecutionResult.Error(
                                            e.localizedMessage ?: "Offline text reader could not parse this certificate."
                                        )
                                    )
                                }
                            }
                        }
                    }
                    .addOnFailureListener { err ->
                        if (!baseBitmap.isRecycled) baseBitmap.recycle()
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

    private fun finishSuccessfully(
        parsed: PsaBirthCertificateEngine.ParsedBirthCertificate,
        rawText: String,
        quality: PhotoQualityReport,
        previewThumb: Bitmap?,
        onStageChanged: (stage: Int, thumbnail: Bitmap?) -> Unit,
        onComplete: (ScanExecutionResult) -> Unit
    ) {
        mainHandler.post {
            onStageChanged(3, previewThumb)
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

    /**
     * Re-scans a user-framed normalized rectangle (0f..1f in source image coordinates) at high
     * resolution (up to 3200px decode + 2.8x crop upscale, clean RGB + SECPA contrast boost)
     * 100% offline. Preserves prior verified Form 102 / BReN document status when provided while
     * upgrading Child Name, Sex, Birth Date, and Registry Number from the zoomed crop.
     */
    fun scanCroppedUriOffline(
        context: Context,
        uri: Uri,
        cropNormLeft: Float,
        cropNormTop: Float,
        cropNormRight: Float,
        cropNormBottom: Float,
        previousParsed: PsaBirthCertificateEngine.ParsedBirthCertificate? = null,
        onStageChanged: (stage: Int, thumbnail: Bitmap?) -> Unit,
        onComplete: (ScanExecutionResult) -> Unit
    ) {
        val appCtx = context.applicationContext
        workerExecutor.execute {
            var fullBitmap: Bitmap? = null
            var previewThumb: Bitmap? = null
            try {
                val isPdf = isPdfUri(appCtx, uri)
                fullBitmap = if (isPdf) {
                    renderPdfFirstPage(appCtx, uri)
                } else {
                    decodeScaledImage(appCtx, uri, maxDim = 3200)
                }
                if (fullBitmap == null) {
                    mainHandler.post {
                        onComplete(ScanExecutionResult.Error("Could not reload the certificate photo for cropped scanning."))
                    }
                    return@execute
                }

                val srcW = fullBitmap.width
                val srcH = fullBitmap.height
                val leftPx = (srcW * cropNormLeft.coerceIn(0f, 0.90f)).toInt()
                val topPx = (srcH * cropNormTop.coerceIn(0f, 0.90f)).toInt()
                val rightPx = (srcW * cropNormRight.coerceIn(cropNormLeft + 0.08f, 1f)).toInt().coerceAtMost(srcW)
                val bottomPx = (srcH * cropNormBottom.coerceIn(cropNormTop + 0.08f, 1f)).toInt().coerceAtMost(srcH)
                val cropW = (rightPx - leftPx).coerceAtLeast(80).coerceAtMost(srcW - leftPx)
                val cropH = (bottomPx - topPx).coerceAtLeast(80).coerceAtMost(srcH - topPx)

                val cropped = Bitmap.createBitmap(fullBitmap, leftPx, topPx, cropW, cropH)
                previewThumb = createIndependentPreviewCopy(cropped, maxDim = 1080)
                fullBitmap.recycle()
                fullBitmap = null

                mainHandler.post { onStageChanged(2, previewThumb) }

                val targetScale = min(2.8f, 2800f / cropW.coerceAtLeast(1).toFloat()).coerceAtLeast(1.25f)
                val scaledW = (cropped.width * targetScale).toInt().coerceAtMost(2800)
                val scaledH = (cropped.height * targetScale).toInt().coerceAtMost(2200)
                val zoomedRgb = Bitmap.createScaledBitmap(cropped, scaledW, scaledH, true)
                if (zoomedRgb !== cropped) cropped.recycle()

                val quality = PhotoQualityReport(isAcceptable = true, sharpnessScore = 100.0, brightnessScore = 180.0)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

                recognizer.process(InputImage.fromBitmap(zoomedRgb, 0))
                    .addOnSuccessListener { rgbVision ->
                        workerExecutor.execute {
                            val rgbText = buildBoxedReadingOrderText(rgbVision, zoomedRgb.width, zoomedRgb.height, isIdentityCrop = true)
                            val parsedRgb = if (previousParsed != null && previousParsed.isForm102Document) {
                                PsaBirthCertificateEngine.mergeWithIdentityZoomPass(previousParsed, rgbText, preferZoomedFields = true)
                            } else {
                                PsaBirthCertificateEngine.parseOcrText(rgbText)
                            }

                            val needsBoost = !parsedRgb.nameAppearsRedacted && (
                                !parsedRgb.isForm102Document ||
                                !parsedRgb.hasReadableCoreName() ||
                                parsedRgb.birthDateIso.isBlank() ||
                                parsedRgb.sex.isBlank()
                            )

                            if (needsBoost) {
                                val boosted = enhanceForSecpaOcr(zoomedRgb)
                                if (!zoomedRgb.isRecycled) zoomedRgb.recycle()
                                val bW = boosted.width
                                val bH = boosted.height
                                recognizer.process(InputImage.fromBitmap(boosted, 0))
                                    .addOnSuccessListener { boostVision ->
                                        if (!boosted.isRecycled) boosted.recycle()
                                        workerExecutor.execute {
                                            val boostText = buildBoxedReadingOrderText(boostVision, bW, bH, isIdentityCrop = true)
                                            val finalParsed = when {
                                                parsedRgb.isForm102Document -> PsaBirthCertificateEngine.mergeWithIdentityZoomPass(parsedRgb, boostText, preferZoomedFields = !parsedRgb.hasReadableCoreName())
                                                previousParsed != null && previousParsed.isForm102Document -> PsaBirthCertificateEngine.mergeWithIdentityZoomPass(previousParsed, boostText, preferZoomedFields = true)
                                                else -> PsaBirthCertificateEngine.parseOcrText(boostText).let { p ->
                                                    if (p.isForm102Document || p.wrongFormType.isNotEmpty()) p else parsedRgb
                                                }
                                            }
                                            finishSuccessfully(finalParsed, "$rgbText\n--- CROPPED SECPA BOOST ---\n$boostText", quality, previewThumb, onStageChanged, onComplete)
                                        }
                                    }
                                    .addOnFailureListener {
                                        if (!boosted.isRecycled) boosted.recycle()
                                        finishSuccessfully(parsedRgb, rgbText, quality, previewThumb, onStageChanged, onComplete)
                                    }
                            } else {
                                if (!zoomedRgb.isRecycled) zoomedRgb.recycle()
                                finishSuccessfully(parsedRgb, rgbText, quality, previewThumb, onStageChanged, onComplete)
                            }
                        }
                    }
                    .addOnFailureListener { err ->
                        if (!zoomedRgb.isRecycled) zoomedRgb.recycle()
                        mainHandler.post {
                            onComplete(ScanExecutionResult.Error(err.localizedMessage ?: "Offline text reader could not read the cropped region."))
                        }
                    }
            } catch (e: Exception) {
                try { if (fullBitmap != null && !fullBitmap.isRecycled) fullBitmap.recycle() } catch (_: Exception) {}
                mainHandler.post {
                    onComplete(ScanExecutionResult.Error(e.localizedMessage ?: "Could not process the cropped certificate area."))
                }
            }
        }
    }

    /**
     * Locates the Item 1–4 top identity region (Child Name, Sex, Date of Birth) using Pass 1 ML Kit
     * bounding boxes, crops it cleanly (trimming outer SECPA margins on full-page BReN sheets), and
     * upscales up to 2.8x so faint 7–8pt printed names become bold and crisp for Pass 2 ML Kit.
     */
    private fun cropAndScaleIdentityStrip(
        source: Bitmap,
        pass1VisionText: com.google.mlkit.vision.text.Text,
        excludeOcrgSidebar: Boolean = false,
        trimOuterSecpaMargins: Boolean = false
    ): Bitmap? {
        return try {
            val w = source.width
            val h = source.height
            if (w < 200 || h < 200) return null

            val lines = pass1VisionText.textBlocks.flatMap { it.lines }
            var topY = (h * (if (trimOuterSecpaMargins) 0.06f else 0.10f)).toInt()
            var bottomY = (h * 0.48f).toInt()

            var headerTop: Int? = null
            var sexOrBirthBottom: Int? = null

            for (line in lines) {
                val box = line.boundingBox ?: continue
                val u = line.text.uppercase(Locale.ROOT)
                if (u.contains("CERTIFICATE OF LIVE BIRTH") || u.contains("PROVINCE") || u.contains("CITY/MUNICIPALITY") || u.contains("REGISTRY NO")) {
                    headerTop = if (headerTop == null) box.top else min(headerTop, box.top)
                }
                if (u.contains("PLACE OF BIRTH") || u.contains("TYPE OF BIRTH") || u.contains("5A")) {
                    sexOrBirthBottom = if (sexOrBirthBottom == null) box.bottom else max(sexOrBirthBottom, box.bottom)
                }
            }

            if (headerTop != null) {
                topY = (headerTop - (h * 0.02f).toInt()).coerceIn(0, (h * 0.50f).toInt())
            }
            if (sexOrBirthBottom != null && sexOrBirthBottom > topY + (h * 0.14f).toInt()) {
                bottomY = (sexOrBirthBottom + (h * 0.04f).toInt()).coerceIn(topY + (h * 0.16f).toInt(), (h * 0.85f).toInt())
            } else {
                bottomY = (topY + (h * (if (trimOuterSecpaMargins) 0.42f else 0.36f)).toInt()).coerceAtMost(h)
            }

            val cropLeft = if (trimOuterSecpaMargins && headerTop == null) (w * 0.08f).toInt() else 0
            val cropRight = when {
                excludeOcrgSidebar -> (w * 0.74f).toInt()
                trimOuterSecpaMargins && headerTop == null -> (w * 0.88f).toInt()
                else -> w
            }.coerceAtLeast(cropLeft + 200).coerceAtMost(w)
            val cropW = (cropRight - cropLeft).coerceAtLeast(200).coerceAtMost(w - cropLeft)
            val cropH = (bottomY - topY).coerceAtLeast(100).coerceAtMost(h - topY)
            val cropped = Bitmap.createBitmap(source, cropLeft, topY, cropW, cropH)

            // Upscale to crisp ~2800px width (up to 2.8x) so faint 7-8pt 1993 typewriter print becomes bold & clear
            val targetScale = min(2.8f, 2800f / cropW.coerceAtLeast(1).toFloat()).coerceAtLeast(1.35f)
            val scaledW = (cropped.width * targetScale).toInt().coerceAtMost(2800)
            val scaledH = (cropped.height * targetScale).toInt().coerceAtMost(2000)
            val scaled = Bitmap.createScaledBitmap(cropped, scaledW, scaledH, true)
            if (scaled !== cropped) cropped.recycle()
            scaled
        } catch (_: Exception) {
            null
        }
    }

    private fun detectOcrgSidebar(visionText: com.google.mlkit.vision.text.Text): Boolean {
        val fullUpper = visionText.textBlocks.flatMap { it.lines }
            .joinToString("\n") { it.text }
            .uppercase(Locale.ROOT)
        return fullUpper.contains("OCRG") ||
            fullUpper.contains("OCAG") ||
            fullUpper.contains("CCRG") ||
            fullUpper.contains("USE ONLY") ||
            fullUpper.contains("U8E") ||
            fullUpper.contains("POPULATION REFERENCE") ||
            fullUpper.contains("REMARKS/ANNOTATION")
    }

    /**
     * Adaptive SECPA Ink-Boost Contrast Enhancer (100% offline, <10ms):
     * 1. Measures the real lighting histogram on a tiny 200px probe so both dim indoor photos AND
     *    brightly lit faded certificates get exact ink-to-paper separation.
     * 2. Uses weighted grayscale (0.42R + 0.43G + 0.15B) to lighten pale green/yellow PSA SECPA
     *    background patterns straight to clean white (78th percentile -> 255) while pulling faint
     *    typewriter/laser ink (2nd percentile) down to crisp dark black.
     */
    private fun enhanceForSecpaOcr(source: Bitmap): Bitmap {
        val probeW = 200
        val probeH = ((source.height.toFloat() / source.width.coerceAtLeast(1).toFloat()) * probeW)
            .toInt()
            .coerceIn(60, 260)
        val probe = Bitmap.createScaledBitmap(source, probeW, probeH, true)
        val pixels = IntArray(probeW * probeH)
        probe.getPixels(pixels, 0, probeW, 0, 0, probeW, probeH)
        if (probe !== source) probe.recycle()

        val hist = IntArray(256)
        for (c in pixels) {
            val luma = (0.42f * Color.red(c) + 0.43f * Color.green(c) + 0.15f * Color.blue(c))
                .toInt()
                .coerceIn(0, 255)
            hist[luma]++
        }
        val total = pixels.size.coerceAtLeast(1)
        val lowTarget = (total * 0.02f).toInt()
        val highTarget = (total * 0.78f).toInt()
        var acc = 0
        var pLow = 40
        var pHigh = 210
        var foundLow = false
        for (lvl in 0..255) {
            acc += hist[lvl]
            if (!foundLow && acc >= lowTarget) {
                pLow = lvl
                foundLow = true
            }
            if (acc >= highTarget) {
                pHigh = lvl
                break
            }
        }
        val range = (pHigh - pLow).coerceAtLeast(40).toFloat()
        val scale = (255f / range).coerceIn(1.25f, 3.0f)
        val offset = (-pLow * scale).coerceIn(-450f, 50f)

        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val grayMatrix = ColorMatrix(
            floatArrayOf(
                0.30f, 0.62f, 0.08f, 0f, 0f,
                0.30f, 0.62f, 0.08f, 0f, 0f,
                0.30f, 0.62f, 0.08f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val stretchMatrix = ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, offset,
                0f, scale, 0f, 0f, offset,
                0f, 0f, scale, 0f, offset,
                0f, 0f, 0f, 1f, 0f
            )
        )
        grayMatrix.postConcat(stretchMatrix)
        paint.colorFilter = ColorMatrixColorFilter(grayMatrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    /**
     * Groups ML Kit OCR lines sitting on the same visual horizontal row (left-to-right),
     * reconstructing real multi-column PSA Form 102 rows like:
     *   "18   DECEMBER   1965"
     *   "X 2 Female"
     *   "BRGY. PALIGAWAN   BALETE   BATANGAS"
     *
     * Smart Right-Edge Protection:
     * NEVER blindly slices off alphabetic names in the right third of modern PSA Form 102 sheets
     * (where the child's Last Name sits at 65%–92% width!). Only removes verified OCRG sidebar
     * coding labels and pure numeric coding boxes.
     */
    private fun buildBoxedReadingOrderText(
        visionText: com.google.mlkit.vision.text.Text,
        imageWidth: Int,
        imageHeight: Int,
        isIdentityCrop: Boolean = false
    ): String {
        val rawLines = visionText.textBlocks.flatMap { it.lines }
        val fullUpper = rawLines.joinToString("\n") { it.text }.uppercase(Locale.ROOT)
        val hasOcrgSidebar = fullUpper.contains("OCRG") ||
            fullUpper.contains("OCAG") ||
            fullUpper.contains("CCRG") ||
            fullUpper.contains("USE ONLY") ||
            fullUpper.contains("U8E") ||
            fullUpper.contains("POPULATION REFERENCE") ||
            fullUpper.contains("REMARKS/ANNOTATION")

        val positioned = rawLines
            .mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                val txt = line.text.trim()
                if (txt.isEmpty()) return@mapNotNull null

                // Filter stray single vertical letters in the leftmost 8% gutter ("C H I L D" / "M O T H E R" / "F A T H E R" strip)
                if (imageWidth > 0 && box.right < (imageWidth * 0.09f) && txt.length == 1 && txt[0].isLetter()) {
                    return@mapNotNull null
                }

                // Only filter right-edge OCRG coding boxes on older forms that actually have an OCRG sidebar,
                // and NEVER discard alphabetic surname words (>=3 letters) sitting in the right column!
                if (hasOcrgSidebar && imageWidth > 0 && imageHeight > 0) {
                    val isFarRight = box.left > (imageWidth * 0.68f)
                    val inVerticalBody = isIdentityCrop || (box.top > (imageHeight * 0.19f) && box.top < (imageHeight * 0.86f))
                    if (isFarRight && inVerticalBody && isOcrgSidebarNoise(txt)) {
                        return@mapNotNull null
                    }
                }
                Triple(txt, box, box.centerY())
            }
            .sortedBy { it.third }

        if (positioned.isEmpty()) return visionText.text

        val rows = mutableListOf<MutableList<Triple<String, Rect, Int>>>()
        for (item in positioned) {
            val itemHeight = item.second.height().coerceAtLeast(10)
            val matchingRow = rows.lastOrNull()?.let { lastRow ->
                val rowAvgY = lastRow.map { it.third }.average()
                val rowAvgH = lastRow.map { it.second.height().coerceAtLeast(10) }.average()
                val tolerance = max(itemHeight, rowAvgH.toInt()) * 0.72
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

    private fun isOcrgSidebarNoise(txt: String): Boolean {
        val u = txt.uppercase(Locale.ROOT).trim()
        if (u.contains("OCRG") || u.contains("OCAG") || u.contains("CCRG") || u.contains("USE ONLY") ||
            u.contains("U8E") || u.contains("OLY") || u.contains("ONIY") ||
            u.contains("POPULATION") || u.contains("POPUTATTO") || u.contains("POPULATTO") ||
            u.contains("REFERENCE") || u.contains("NEFERENC") ||
            u.contains("REMARKS") || u.contains("ANNOTATION")
        ) {
            return true
        }
        // Pure numeric coding boxes like "41", "45 50", "62 64" (no real alphabetic surname letters)
        val letters = u.count { it in 'A'..'Z' }
        val digits = u.count { it in '0'..'9' }
        return digits > 0 && letters <= 1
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
                        val scale = (2200f / max(page.width, page.height).coerceAtLeast(1)).coerceIn(1.5f, 3.0f)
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
