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
 * Two platform constraints shape the implementation:
 *
 * 1. The sweep must be applied per visual line via the text Layout (the old
 *    single LinearGradient stretched across the whole view lit every line of
 *    a wrapped lyric in the same X pass).
 * 2. The revealed pass must be drawn through TextView's own draw path
 *    (super.onDraw), NOT through StaticLayout.draw(canvas): on current
 *    Android hardware rendering, a manual StaticLayout.draw() inside onDraw
 *    records glyph draws that never composite (verified on device - canvas
 *    rects inside the same clip rendered, the layout's glyphs did not),
 *    which left the sweep invisible whenever the glow (focus blur) was off:
 *    the overlay painted the same gray as the base pass looked, so nothing
 *    ever appeared to move. super.onDraw honors the live text color, so the
 *    per-line clip + active color combination renders reliably.
 */
class LyricLineView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0,
) : AppCompatTextView(context, attrs, defStyleAttr) {

    private var progress: Float = 0.0f
    private var activeColor: Int = Color.BLUE
    private var inactiveColor: Int = Color.GRAY
    private var glowEnabled: Boolean = true

    fun setProgress(progress: Float, activeColor: Int, inactiveColor: Int) {
        var coercedProgress = progress.coerceIn(0.0f, 1.0f)
        // Guard against position jitter inside a line: a tiny backward step
        // (a few ms of MediaController jitter just after a line starts, or
        // while it is masked by the boundary guard upstream) must not flash
        // the sweep back. Real backward jumps (seeking) are far larger than
        // 5% of the line and are still honored.
        if (coercedProgress < this.progress && (this.progress - coercedProgress) < 0.05f) {
            coercedProgress = this.progress
        }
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

        // The glow shadow itself is applied per draw pass in onDraw() so it
        // follows the revealed sweep instead of pre-lighting unrevealed text,
        // and only while the focus-blur Look & Feel setting is on.
        glowEnabled = useFocusBlur
        if (useFocusBlur && !isActive) {
            this.applyBlurEffect(4f)
        } else {
            this.applyBlurEffect(0f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        val textLength = text?.length ?: 0

        if (progress <= 0f || layout == null || textLength == 0) {
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            setTextColor(inactiveColor)
            super.onDraw(canvas)
            return
        }

        // Base pass: whole line inactive, no glow - previously the 16px shadow
        // was a paint property that also pre-lit unrevealed characters, which
        // made the sweep boundary invisible.
        setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        setTextColor(inactiveColor)
        super.onDraw(canvas)

        // Karaoke reveal: progress maps to a *fractional* character position so
        // the boundary glides continuously instead of popping whole characters.
        val revealFraction = (progress * textLength).coerceIn(0f, textLength.toFloat())
        if (revealFraction <= 0f) return

        // The glow follows the sweep: only the overlay (revealed) passes carry
        // the shadow layer, and only when the focus-blur setting is enabled.
        val glowPx = 10f
        if (glowEnabled) {
            setShadowLayer(glowPx, 0f, 0f, activeColor)
        } else {
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
        setTextColor(activeColor)

        for (line in 0 until layout.lineCount) {
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val revealedFloat = revealFraction - lineStart
            if (revealedFloat <= 0f) break

            val xEnd: Float = when {
                revealedFloat >= (lineEnd - lineStart) -> layout.getLineRight(line)
                else -> {
                    val i = revealedFloat.toInt()
                    val x0 = layout.getPrimaryHorizontal(lineStart + i)
                    val nextIdx = lineStart + i + 1
                    // For the LAST character of a wrapped line, the next
                    // character lives on the following visual line: its
                    // primary horizontal is that line's LEFT edge, so
                    // interpolating toward it would glide the boundary
                    // backwards across the whole line for one character's
                    // duration (a visible flash-back right before the next
                    // line starts). The line's right edge is the correct
                    // sweep end for its final character.
                    val x1 = if (nextIdx >= lineEnd) layout.getLineRight(line)
                             else layout.getPrimaryHorizontal(nextIdx)
                    // Belt-and-suspenders for complex-script clusters where
                    // successive code points can resolve to non-monotonic x
                    // positions: the boundary within a visual line must never
                    // move backwards.
                    (x0 + (x1 - x0) * (revealedFloat - i)).coerceAtLeast(x0)
                }
            }

            // Clip exactly at xEnd: expanding it by the glow radius would also
            // draw the next unrevealed characters in the active color (the clip
            // is the only mask), so the glow is simply cut at the boundary -
            // imperceptible at 10px against the inactive text behind it.
            canvas.save()
            canvas.clipRect(
                0f,
                layout.getLineTop(line).toFloat(),
                xEnd.coerceAtLeast(0f),
                layout.getLineBottom(line).toFloat()
            )
            // Draw through TextView's own path (see class doc): StaticLayout
            // hand-drawn here would not composite its glyphs on hardware.
            super.onDraw(canvas)
            canvas.restore()
        }
    }
}
