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

/** Render only when the visible text changes. Anchor the full block inside the selected edge. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class CaptionOverlay(
    private val timeline: SubtitleTimeline,
    private val background: SubtitleBackground,
    private val layout: SubtitleLayout,
) : BitmapOverlay() {
    @Volatile var rendered = false
        private set
    private lateinit var renderer: CaptionRenderer
    private var lastText = ""
    private val blank = createBitmap(1, 1)
    private var image = blank
    private val anchor = OverlaySettings.Builder()
        .setOverlayFrameAnchor(0f, layout.position.overlayY)
        .setBackgroundFrameAnchor(0f, layout.position.frameY)
        .build()

    override fun configure(videoSize: Size) {
        renderer = CaptionRenderer(videoSize.width, videoSize.height, background, layout)
        image = blank
        lastText = ""
    }

    override fun getOverlaySettings(presentationTimeUs: Long) = anchor

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val text = timeline.textAt(presentationTimeUs)
        if (lastText == text) return image
        lastText = text
        image = if (text.isEmpty()) blank else renderer.render(text).also { rendered = true }
        return image
    }
}

/** Both the settings preview and the export use the same bounds, layout, outline and line boxes. */
internal class CaptionRenderer(
    frameWidth: Int,
    private val height: Int,
    private val background: SubtitleBackground,
    private val layout: SubtitleLayout,
) {
    private val width = (frameWidth * 0.9f).toInt().coerceAtLeast(1)

    fun render(text: String): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = layout.textSize(width, height)
            color = Color.WHITE
        }
        fun arrange() = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        var lines = arrange()
        while (lines.height > height * 0.6 && paint.textSize > 10f) {
            paint.textSize *= 0.85f
            lines = arrange()
        }
        require(lines.height <= height * (1f - layout.position.inset)) { "Caption is too long to fit. Try Embed subtitles." }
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
