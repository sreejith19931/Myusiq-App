package com.music.myusiq.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import com.music.myusiq.utils.applyBlurEffect

/**
 * Karaoke-style lyric line: the active color sweeps through the text in
 * reading order as the line plays.
 *
 * The old implementation stretched a single horizontal LinearGradient across
 * the whole view, which broke on wrapped lines: every visual line of a
 * multiline lyric lit up its start/end in the same X pass (the sweep
 * "passed through multiple lines together", and the last line's end lit
 * before the first line's end). The sweep is now applied per visual line via
 * the text Layout: line 1 fills first, then line 2, and so on.
 */
class LyricLineView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0,
) : AppCompatTextView(context, attrs, defStyleAttr) {

    private var progress: Float = 0.0f
    private var activeColor: Int = Color.BLUE
    private var inactiveColor: Int = Color.GRAY

    fun setProgress(progress: Float, activeColor: Int, inactiveColor: Int) {
        val coercedProgress = progress.coerceIn(0.0f, 1.0f)
        if ((this.progress == coercedProgress) && (this.activeColor == activeColor) && (this.inactiveColor == inactiveColor)) return

        this.progress = coercedProgress
        this.activeColor = activeColor
        this.inactiveColor = inactiveColor
        invalidate()
    }

    fun setActive(isActive: Boolean, useFocusBlur: Boolean = true) {
        val targetScale = if (isActive) 1.08f else 1.0f
        if (scaleX != targetScale) {
            animate().scaleX(targetScale).scaleY(targetScale).setDuration(220).start()
        }

        if (useFocusBlur) {
            if (isActive) {
                setShadowLayer(16f, 0f, 0f, activeColor)
                this.applyBlurEffect(0f)
            } else {
                setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                this.applyBlurEffect(6f)
            }
        } else {
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            this.applyBlurEffect(0f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        val textLength = text?.length ?: 0

        if (progress <= 0f || layout == null || textLength == 0) {
            paint.shader = null
            setTextColor(inactiveColor)
            super.onDraw(canvas)
            return
        }

        // Base pass: the whole line in the inactive color.
        paint.shader = null
        setTextColor(inactiveColor)
        super.onDraw(canvas)

        // Karaoke reveal: map progress to a character index and walk the
        // wrapped visual lines in reading order, clipping each line to the
        // revealed x-extent and redrawing it in the active color.
        val revealed = (progress * textLength).toInt().coerceIn(0, textLength)
        if (revealed <= 0) return

        setTextColor(activeColor)
        for (line in 0 until layout.lineCount) {
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            if (lineStart >= revealed) break

            val revealedInLine = (revealed - lineStart).coerceAtMost(lineEnd - lineStart)
            val xEnd = if (revealedInLine >= lineEnd - lineStart) {
                layout.getLineRight(line)
            } else {
                layout.getPrimaryHorizontal(lineStart + revealedInLine)
            }

            canvas.save()
            canvas.clipRect(
                0f,
                layout.getLineTop(line).toFloat(),
                xEnd.coerceAtLeast(0f),
                layout.getLineBottom(line).toFloat()
            )
            layout.draw(canvas)
            canvas.restore()
        }
    }
}
