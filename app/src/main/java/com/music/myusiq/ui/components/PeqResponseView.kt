package com.music.myusiq.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.music.myusiq.audio.ParametricEqStore
import com.music.myusiq.utils.ThemeUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws the combined magnitude response of the Parametric EQ chain
 * (20 Hz – 20 kHz, log frequency axis) so users can see what their bands
 * do to the sound before trusting sliders. Evaluated at the reference
 * sample rate; the difference vs. 44.1 kHz is inaudible for display.
 */
class PeqResponseView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(6f * resources.displayMetrics.density, 8f * resources.displayMetrics.density), 0f)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val zeroPath = Path()
    private val curvePath = Path()
    private val fillPath = Path()

    private var lastConfigSeen = -1L
    private val refFs = 48000.0

    init {
        val primary = ThemeUtils.getThemeColor(context, android.R.attr.colorPrimary)
        val outline = ThemeUtils.getThemeColor(context, com.google.android.material.R.attr.colorOutlineVariant)
        curvePaint.color = primary
        fillPaint.color = Color.argb(40, Color.red(primary), Color.green(primary), Color.blue(primary))
        gridPaint.color = outline
    }

    /** Call after any ParametricEqStore mutation. */
    fun refresh() {
        lastConfigSeen = -1L
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val pad = 4f * resources.displayMetrics.density
        val midY = h / 2f
        val dbRange = 15f
        val enabled = ParametricEqStore.enabled && ParametricEqStore.bands.isNotEmpty()

        // 0 dB reference line
        zeroPath.reset()
        zeroPath.moveTo(pad, midY)
        zeroPath.lineTo(w - pad, midY)
        canvas.drawPath(zeroPath, gridPaint)

        if (ParametricEqStore.configVersion != lastConfigSeen) {
            lastConfigSeen = ParametricEqStore.configVersion
            rebuildPaths(w, h, pad, midY, dbRange, enabled)
        }
        if (enabled) canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(curvePath, curvePaint)
    }

    private fun rebuildPaths(
        w: Float,
        h: Float,
        pad: Float,
        midY: Float,
        dbRange: Float,
        enabled: Boolean,
    ) {
        val bands = if (enabled) ParametricEqStore.bands else emptyList()
        val preamp = if (enabled) ParametricEqStore.preampDb else 0.0
        val points = 160
        val usableW = w - 2 * pad

        curvePath.reset()
        fillPath.reset()
        var started = false
        for (i in 0..points) {
            val frac = i.toDouble() / points
            // 20 Hz .. 20 kHz log sweep
            val freq = 20.0 * 1000.0.pow(frac)
            val db = responseAt(freq, bands) + preamp
            val clamped = db.coerceIn(-dbRange.toDouble(), dbRange.toDouble())
            val x = pad + (frac * usableW).toFloat()
            val y = (midY - (clamped / dbRange * (h / 2f - 2f))).toFloat()
            if (!started) {
                curvePath.moveTo(x, y)
                fillPath.moveTo(x, midY)
                fillPath.lineTo(x, y)
                started = true
            } else {
                curvePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w - pad, midY)
        fillPath.close()
    }

    /** Combined magnitude (dB) of all peaking bands at [freq], RBJ coefficients. */
    private fun responseAt(freq: Double, bands: List<ParametricEqStore.Band>): Double {
        if (bands.isEmpty()) return 0.0
        val wEval = 2.0 * PI * freq / refFs
        val cosW = cos(wEval)
        val sinW = -sin(wEval)
        val cos2W = cos(2 * wEval)
        val sin2W = -sin(2 * wEval)

        var totalDb = 0.0
        for (b in bands) {
            val A = 10.0.pow(b.gainDb / 40.0)
            val w0 = 2.0 * PI * b.freqHz.coerceIn(1.0, refFs / 2.0 - 1.0) / refFs
            val cw = cos(w0)
            val alpha = sin(w0) / (2.0 * b.q.coerceAtLeast(0.05))
            val a0 = 1.0 + alpha / A
            val b0 = (1.0 + alpha * A) / a0
            val b1 = (-2.0 * cw) / a0
            val b2 = (1.0 - alpha * A) / a0
            val a1 = (-2.0 * cw) / a0
            val a2 = (1.0 - alpha / A) / a0

            val numRe = b0 + b1 * cosW + b2 * cos2W
            val numIm = b1 * sinW + b2 * sin2W
            val denRe = 1.0 + a1 * cosW + a2 * cos2W
            val denIm = a1 * sinW + a2 * sin2W
            val mag = sqrt(numRe * numRe + numIm * numIm) / sqrt(denRe * denRe + denIm * denIm)
            totalDb += 20.0 * log10(mag.coerceAtLeast(1e-9))
        }
        return totalDb
    }
}
