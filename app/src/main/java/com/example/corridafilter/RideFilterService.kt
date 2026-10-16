package com.example.corridafilter

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class RideFilterService : AccessibilityService() {

    private lateinit var prefs: Prefs
    private var lastScan = 0L
    private var lastScreenshot = 0L
    private var screenshotInProgress = false
    private var recognizer: TextRecognizer? = null
    private val retryHandler = Handler(Looper.getMainLooper())
    private var retryRunnable: Runnable? = null
    private var activeDeclineKey: String? = null
    private var activeDeclineBounds: Rect? = null
    private var activeDeclineValue: Float? = null
    private var activeDeclineStartedAt = 0L
    private var activeDeclineTaps = 0
    private var missingOfferConfirmations = 0

    private companion object {
        const val RETRY_INTERVAL_MS = 500L
        const val MAX_DECLINE_DURATION_MS = 15_000L
        const val MAX_DECLINE_TAPS = 30
    }

    // O diagnóstico também deve exercitar o fluxo real de recusa abaixo do mínimo.
    private val refusalEnabled: Boolean
        get() = prefs.accessibilityDisclosureAccepted &&
            (prefs.enabled || (BuildConfig.SHOW_DIAGNOSTICS && prefs.diagnosticEnabled))

    override fun onServiceConnected() {
        prefs = Prefs(this)
        NotificationHelper.update(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !refusalEnabled) return

        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 250) return          // debounce: no máx. ~4 varreduras/s
        lastScan = now
        captureAndReadScreen()
    }

    @android.annotation.TargetApi(30)
    private fun captureAndReadScreen(force: Boolean = false) {
        if (Build.VERSION.SDK_INT < 30) {
            return
        }

        val now = SystemClock.uptimeMillis()
        if (screenshotInProgress || (!force && now - lastScreenshot < 1200)) return
        lastScreenshot = now
        screenshotInProgress = true

        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    var bitmap: Bitmap? = null
                    try {
                        val hardwareBuffer = screenshot.hardwareBuffer
                        val hardwareBitmap = try {
                            Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                                ?: throw IllegalStateException("não foi possível abrir o buffer da captura")
                        } catch (error: Exception) {
                            hardwareBuffer.close()
                            throw error
                        }
                        val softwareBitmap = try {
                            hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                ?: throw IllegalStateException("não foi possível copiar a captura")
                        } finally {
                            hardwareBitmap.recycle()
                            hardwareBuffer.close()
                        }
                        bitmap = softwareBitmap
                        val input = InputImage.fromBitmap(softwareBitmap, 0)
                        val textRecognizer = recognizer
                            ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { recognizer = it }
                        textRecognizer.process(input)
                            .addOnSuccessListener { result -> handleOcrResult(result, softwareBitmap) }
                            .addOnFailureListener {
                                scheduleDeclineRetry()
                            }
                            .addOnCompleteListener {
                                bitmap?.recycle()
                                bitmap = null
                                screenshotInProgress = false
                            }
                    } catch (error: Exception) {
                        bitmap?.recycle()
                        screenshotInProgress = false
                        scheduleDeclineRetry()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    screenshotInProgress = false
                    scheduleDeclineRetry()
                }
            })
        } catch (error: Exception) {
            screenshotInProgress = false
            scheduleDeclineRetry()
        }
    }

    private fun handleOcrResult(result: Text, screenshot: Bitmap) {
        val text = result.text
        val perKm = RideParser.parsePerKm(text)
        val hasAction = Regex("\\b(?:selecionar|aceitar)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val hasRideClass = Regex("\\b(?:Uber\\s?(?:X|XL|Black|Comfort|Bag|Moto)|Priority|Exclusivo)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
        // Cartões exclusivos podem mostrar "Priority" e "Exclusivo" em vez de UberX.
        val looksLikeOffer = (perKm != null && (hasRideClass || hasAction)) ||
            (hasRideClass && hasAction)

        if (perKm == null) {
            if (activeDeclineKey != null) {
                if (activeDeclineTaps > 0 && !looksLikeOffer) {
                    missingOfferConfirmations++
                    if (missingOfferConfirmations >= 2) finishDecline(true)
                    else scheduleDeclineRetry()
                } else {
                    missingOfferConfirmations = 0
                    scheduleDeclineRetry()
                }
            } else if (looksLikeOffer) {
                logDecision(null, refused = false)
            } else {
                cancelDeclineRetry()
            }
            return
        }

        val fare = Regex("R\\$\\s*(\\d{1,4}(?:[.,]\\d{1,2})?)", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1).orEmpty()
        val key = "${String.format(java.util.Locale.US, "%.2f", perKm)}|$fare"
        if (looksLikeOffer) prefs.recordRide(key, perKm, refused = false)

        if (activeDeclineKey != null && activeDeclineKey != key) {
            // Uma leitura parcial não prova que a oferta anterior fechou.
            if (looksLikeOffer) finishDecline(activeDeclineTaps > 0)
            else {
                scheduleDeclineRetry()
                return
            }
        }

        if (!refusalEnabled || perKm >= prefs.minPerKm) {
            logDecision(perKm, refused = false)
            cancelDeclineRetry()
            return
        }

        if (!looksLikeOffer) {
            if (activeDeclineKey == key) scheduleDeclineRetry()
            else logDecision(perKm, refused = false)
            return
        }

        val declineBounds = findVisualX(screenshot) ?: findDeclineButton(result)
        if (declineBounds == null) {
            if (activeDeclineKey == key) {
                // Espera outra captura nítida; não toca às cegas na posição antiga.
                scheduleDeclineRetry()
            } else {
                logDecision(perKm, refused = false)
                cancelDeclineRetry()
            }
            return
        }

        if (activeDeclineKey != key) {
            activeDeclineKey = key
            activeDeclineStartedAt = SystemClock.uptimeMillis()
            activeDeclineTaps = 0
            missingOfferConfirmations = 0
        }
        activeDeclineValue = perKm
        activeDeclineBounds = Rect(declineBounds)
        attemptDecline(key)
    }

    private fun attemptDecline(key: String) {
        if (activeDeclineKey != key) return
        if (!refusalEnabled || SystemClock.uptimeMillis() - activeDeclineStartedAt >= MAX_DECLINE_DURATION_MS ||
            activeDeclineTaps >= MAX_DECLINE_TAPS
        ) {
            finishDecline(false)
            return
        }

        val bounds = activeDeclineBounds ?: return
        val accepted = tapBounds(bounds) { completed ->
            if (activeDeclineKey != key) return@tapBounds
            if (completed) {
                activeDeclineTaps++
            }
            scheduleDeclineRetry()
        }
        if (!accepted) scheduleDeclineRetry()
    }

    private fun scheduleDeclineRetry() {
        val key = activeDeclineKey ?: return
        retryRunnable?.let(retryHandler::removeCallbacks)
        retryRunnable = Runnable {
            if (activeDeclineKey != key) return@Runnable
            if (!refusalEnabled || SystemClock.uptimeMillis() - activeDeclineStartedAt >= MAX_DECLINE_DURATION_MS ||
                activeDeclineTaps >= MAX_DECLINE_TAPS
            ) {
                finishDecline(false)
            } else {
                captureAndReadScreen(force = true)
            }
        }
        retryHandler.postDelayed(retryRunnable!!, RETRY_INTERVAL_MS)
    }

    private fun finishDecline(refused: Boolean) {
        val key = activeDeclineKey
        val value = activeDeclineValue
        if (key != null && value != null) prefs.recordRide(key, value, refused)
        logDecision(activeDeclineValue, refused)
        cancelDeclineRetry()
        activeDeclineKey = null
        activeDeclineBounds = null
        activeDeclineValue = null
        activeDeclineStartedAt = 0L
        activeDeclineTaps = 0
        missingOfferConfirmations = 0
    }

    private fun cancelDeclineRetry() {
        retryRunnable?.let(retryHandler::removeCallbacks)
        retryRunnable = null
    }

    private fun findDeclineButton(result: Text): Rect? {
        val declineLabels = listOf("recusar", "rejeitar", "ignorar", "dispensar", "não aceitar", "nao aceitar")
        val lines = result.textBlocks.flatMap { it.lines }
        lines.firstOrNull { line -> declineLabels.any { line.text.contains(it, ignoreCase = true) } }
            ?.boundingBox?.takeUnless { it.isEmpty }?.let { return Rect(it) }

        return null
    }

    /** Compara o cartão do X recortado da captura do usuário com a tela atual. */
    private fun findVisualX(bitmap: Bitmap): Rect? {
        val scale = 3
        val screenWidth = (bitmap.width / scale).coerceAtLeast(1)
        val screenHeight = (bitmap.height / scale).coerceAtLeast(1)
        val smallScreen = Bitmap.createScaledBitmap(bitmap, screenWidth, screenHeight, true)
        val templateSource = BitmapFactory.decodeResource(resources, R.drawable.decline_button_template)
            ?: run {
                smallScreen.recycle()
                return null
            }
        try {
            val screenPixels = IntArray(screenWidth * screenHeight)
            smallScreen.getPixels(screenPixels, 0, screenWidth, 0, 0, screenWidth, screenHeight)
            val targetCenterX = screenWidth * 0.854
            val targetCenterY = screenHeight * 0.509
            var bestError = Double.MAX_VALUE
            var bestCenterX = -1
            var bestCenterY = -1

            // Testa alguns tamanhos próximos ao botão das capturas enviadas.
            for (size in intArrayOf(42, 44, 46, 48)) {
                val template = Bitmap.createScaledBitmap(templateSource, size, size, true)
                try {
                    val templatePixels = IntArray(size * size)
                    template.getPixels(templatePixels, 0, size, 0, 0, size, size)
                    val expectedLeft = targetCenterX - size / 2.0
                    val expectedTop = targetCenterY - size / 2.0
                    val leftRange = (screenWidth * 0.06).toInt()
                    val topRange = (screenHeight * 0.08).toInt()
                    val minLeft = (expectedLeft - leftRange).toInt().coerceAtLeast(0)
                    val maxLeft = (expectedLeft + leftRange).toInt().coerceAtMost(screenWidth - size)
                    val minTop = (expectedTop - topRange).toInt().coerceAtLeast(0)
                    val maxTop = (expectedTop + topRange).toInt().coerceAtMost(screenHeight - size)

                    for (top in minTop..maxTop step 2) {
                        for (left in minLeft..maxLeft step 2) {
                            var totalError = 0L
                            var samples = 0
                            for (y in 0 until size step 2) {
                                for (x in 0 until size step 2) {
                                    val actual = screenPixels[(top + y) * screenWidth + left + x]
                                    val expected = templatePixels[y * size + x]
                                    val actualLuma = (android.graphics.Color.red(actual) * 299 +
                                        android.graphics.Color.green(actual) * 587 +
                                        android.graphics.Color.blue(actual) * 114) / 1000
                                    val expectedLuma = (android.graphics.Color.red(expected) * 299 +
                                        android.graphics.Color.green(expected) * 587 +
                                        android.graphics.Color.blue(expected) * 114) / 1000
                                    totalError += kotlin.math.abs(actualLuma - expectedLuma)
                                    samples++
                                }
                            }
                            val meanError = totalError.toDouble() / samples
                            if (meanError < bestError) {
                                bestError = meanError
                                bestCenterX = left + size / 2
                                bestCenterY = top + size / 2
                            }
                        }
                    }
                } finally {
                    if (template !== templateSource) template.recycle()
                }
            }
            // Rejeita cruzamentos do mapa e outros padrões que não sejam o botão X.
            if (bestCenterX < 0 || bestError > 24.0) return null
            val x = (bestCenterX * bitmap.width.toFloat() / screenWidth).toInt()
            val y = (bestCenterY * bitmap.height.toFloat() / screenHeight).toInt()
            return Rect(x - 4, y - 4, x + 4, y + 4)
        } finally {
            smallScreen.recycle()
            templateSource.recycle()
        }
    }

    private fun tapBounds(bounds: Rect, onResult: (Boolean) -> Unit): Boolean {
        if (bounds.isEmpty) return false
        val x = bounds.exactCenterX().toInt()
        val y = bounds.exactCenterY().toInt()
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = onResult(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = onResult(false)
        }, null)
    }

    private fun logDecision(perKm: Float?, refused: Boolean) {
        if (!BuildConfig.SHOW_DIAGNOSTICS || !prefs.diagnosticEnabled) return
        val value = perKm?.let { String.format(java.util.Locale("pt", "BR"), "R$ %.2f", it) }
            ?: "Não identificado"
        val entry = "Valor/KM: $value\nRecusado: ${if (refused) "Sim" else "Não"}\n\n"
        prefs.diagnosticLog = (prefs.diagnosticLog + entry).takeLast(12000)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        cancelDeclineRetry()
        recognizer?.close()
        recognizer = null
        NotificationHelper.cancel(this)
        super.onDestroy()
    }
}
