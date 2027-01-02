package io.github.bl1eaker.aniworld

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings

/** Render only when the visible text changes. Keep the baseline within the bottom safe area. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class CaptionOverlay(
    private val timeline: SubtitleTimeline,
    private val background: SubtitleBackground,
) : BitmapOverlay() {
    @Volatile var rendered = false
        private set
    private var width = 1
    private var height = 1
    private var lastText = ""
    private val blank = createBitmap(1, 1)
    private var image = blank
    private val anchor = OverlaySettings.Builder()
        .setOverlayFrameAnchor(0f, -1f)
        .setBackgroundFrameAnchor(0f, -0.88f)
        .build()

    override fun configure(videoSize: Size) {
        width = (videoSize.width * 0.9f).toInt().coerceAtLeast(1)
        height = videoSize.height
        image = blank
        lastText = ""
    }

    override fun getOverlaySettings(presentationTimeUs: Long) = anchor

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val text = timeline.textAt(presentationTimeUs)
        if (lastText == text) return image
        lastText = text
        image = if (text.isEmpty()) blank else render(text).also { rendered = true }
        return image
    }

    private fun render(text: String): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = minOf(height * 0.054f, width * 0.052f).coerceAtLeast(1f)
            color = Color.WHITE
        }
        fun layout() = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        var lines = layout()
        while (lines.height > height * 0.6 && paint.textSize > 10f) {
            paint.textSize *= 0.85f
            lines = layout()
        }
        require(lines.height <= height) { "Caption is too long to fit. Try Embed subtitles." }
        return createBitmap(width, lines.height).also {
            val canvas = Canvas(it)
            when (background) {
                SubtitleBackground.BLACK -> {
                    val backing = Paint().apply { color = 0xb8000000.toInt() }
                    val padding = paint.textSize * 0.3f
                    for (i in 0 until lines.lineCount) {
                        canvas.drawRect(
                            lines.getLineLeft(i) - padding, lines.getLineTop(i).toFloat(),
                            lines.getLineRight(i) + padding, lines.getLineBottom(i).toFloat(), backing,
                        )
                    }
                }
                SubtitleBackground.TRANSPARENT -> {
                    // Outline just the glyphs so bright scenes remain legible without a box.
                    paint.style = Paint.Style.STROKE
                    paint.strokeJoin = Paint.Join.ROUND
                    paint.strokeWidth = (paint.textSize * 0.15f).coerceAtLeast(2f)
                    paint.color = Color.BLACK
                    lines.draw(canvas)
                    paint.style = Paint.Style.FILL
                    paint.color = Color.WHITE
                }
            }
            lines.draw(canvas)
        }
    }
}
