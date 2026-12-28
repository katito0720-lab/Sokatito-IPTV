package com.streamvault.feature.playback.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.streamvault.core.navigation.SportsScoreboard
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Main-thread owner. Keep OCR off the playback loop and discard stale feed results. */
internal class SportsScoreReader(
    private val scope: CoroutineScope,
    private val teams: SportsScoreboard,
) {
    private val client = lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private var task: Job? = null
    private var monitor = SportsMatchMonitor(teams)
    private var version: Long? = null
    private var next = 0L
    private var mismatch = false

    fun reset() {
        if (version == null) return
        task?.cancel()
        version = null
        mismatch = false
        monitor = SportsMatchMonitor(teams)
    }

    fun poll(now: Long, request: Long, renderView: () -> View?): Boolean {
        if (version != request) {
            reset()
            version = request
            next = now + 4_000
        }
        if (mismatch || now < next || task?.isCompleted == false) return mismatch
        next = now + 6_000
        val output = renderView()?.videoOutput()?.takeIf { it.isAttachedToWindow } ?: return false
        task = scope.launch {
            try {
                val frame = withTimeoutOrNull(900) { output.copySportsFrame(1600, 900) } ?: return@launch
                val bands = try {
                    withContext(Dispatchers.IO) { readBands(frame) }
                } finally {
                    frame.recycle()
                }
                if (version == request) mismatch = monitor.observe(now, bands)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An unsupported decoder or unavailable model is not a reason to change feeds.
                next = now + 60_000
            } catch (_: LinkageError) {
                next = Long.MAX_VALUE
            }
        }
        return false
    }

    // Read just the scoreboard margins. Neither pixels nor recognised text are saved or logged.
    private fun readBands(frame: Bitmap): List<String> {
        val h = frame.height / 5
        val strip = Bitmap.createBitmap(frame.width, 2 * h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        canvas.drawBitmap(frame, Rect(0, 0, frame.width, h), Rect(0, 0, frame.width, h), null)
        canvas.drawBitmap(frame, Rect(0, frame.height - h, frame.width, frame.height),
            Rect(0, h, frame.width, 2 * h), null)
        val scan = client.value.process(InputImage.fromBitmap(strip, 0))
        scan.addOnCompleteListener { strip.recycle() }
        val result = Tasks.await(scan, 5, TimeUnit.SECONDS)
        val (top, bottom) = result.textBlocks.flatMap { it.lines }.partition {
            (it.boundingBox?.centerY() ?: h) < h
        }
        return listOf(top, bottom).map { lines -> lines.joinToString(" ") { it.text } }
    }

    fun close() {
        reset()
        if (client.isInitialized()) client.value.close()
    }
}
