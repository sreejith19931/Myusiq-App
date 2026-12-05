package com.music.myusiq.utils

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

fun View.applySpringClick(onClick: (() -> Unit)? = null) {
    val scaleXAnim = SpringAnimation(this, DynamicAnimation.SCALE_X, 1f).apply {
        spring.dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
        spring.stiffness = SpringForce.STIFFNESS_LOW
    }
    val scaleYAnim = SpringAnimation(this, DynamicAnimation.SCALE_Y, 1f).apply {
        spring.dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
        spring.stiffness = SpringForce.STIFFNESS_LOW
    }

    setOnTouchListener { v, event ->
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                scaleXAnim.cancel()
                scaleYAnim.cancel()
                this.scaleX = 0.9f
                this.scaleY = 0.9f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                scaleXAnim.start()
                scaleYAnim.start()
                if (event.action == MotionEvent.ACTION_UP) {
                    onClick?.invoke() ?: v.performClick()
                }
            }
        }
        true
    }
}

fun View.applyBlurEffect(radius: Float) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (radius > 0) {
            val blurEffect = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            this.setRenderEffect(blurEffect)
        } else {
            this.setRenderEffect(null)
        }
    }
}

fun View.performHapticClick(listener: View.OnClickListener? = null) {
    setOnClickListener { v ->
        v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        listener?.onClick(v)
    }
}

fun View.performHapticClick(onClick: (View) -> Unit) {
    setOnClickListener { v ->
        v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        onClick(v)
    }
}

/**
 * Material [Chip] does not reliably honor an XML `android:textAppearance`
 * (its text is rendered through ChipDrawable while the visible paint comes
 * from the TextView), so chips silently fall back to the platform font and
 * break the app typography. Apply the app label typography programmatically —
 * the same way the Equalizer's programmatic preset chips do.
 */
fun Chip.applyAppTypography() {
    val tv = android.util.TypedValue()
    context.theme.resolveAttribute(com.google.android.material.R.attr.textAppearanceLabelLarge, tv, true)
    val resId = if (tv.resourceId != 0) tv.resourceId
        else com.google.android.material.R.style.TextAppearance_Material3_LabelLarge
    setTextAppearance(resId)
}

/** Applies [Chip.applyAppTypography] to every chip in the group. */
fun ChipGroup.applyAppTypographyToChildren() {
    for (i in 0 until childCount) {
        (getChildAt(i) as? Chip)?.applyAppTypography()
    }
}
