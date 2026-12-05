package com.music.myusiq.ui.components

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.util.Log
import androidx.core.graphics.drawable.DrawableCompat
import androidx.mediarouter.app.MediaRouteButton

/**
 * MediaRouteButton reads its `mediaRouteButtonTint` XML attribute once at
 * construction and never re-tints afterwards, so the cast icon kept its stale
 * gray while the player recolors every other icon with the album-art accent
 * in syncControlTints().
 *
 * Re-tinting is complicated because the router installs its indicator through
 * two paths: the public [setRemoteIndicatorDrawable] (overridden here) and a
 * package-private internal setter used by the async icon loader, which we
 * cannot hook. So when the player asks for a new tint we fall back to reading
 * the currently installed drawable via reflection and re-installing a tinted
 * copy through the public setter.
 */
class TintedMediaRouteButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    // Must mirror the stock 2-arg constructor: a plain 0 here would skip the
    // mediaRouteButtonStyle and the cast icon would never be drawn.
    defStyleAttr: Int = androidx.mediarouter.R.attr.mediaRouteButtonStyle
) : MediaRouteButton(context, attrs, defStyleAttr) {

    companion object {
        private const val TAG = "TintedMediaRouteBtn"
    }

    private var indicatorTint: ColorStateList? = null
    private var wrappedIndicator: Drawable? = null

    /** Player calls this whenever the accent color changes. */
    fun setIndicatorTint(tint: ColorStateList?) {
        indicatorTint = tint
        val current = wrappedIndicator ?: fetchRemoteIndicator()
        if (current != null) {
            val wrapped = DrawableCompat.wrap(current.mutate())
            wrappedIndicator = wrapped
            setRemoteIndicatorDrawable(wrapped)
            invalidate()
        }
    }

    override fun setRemoteIndicatorDrawable(d: Drawable?) {
        wrappedIndicator = d?.let { DrawableCompat.wrap(it.mutate()) }
        super.setRemoteIndicatorDrawable(wrappedIndicator?.apply { indicatorTint?.let { setTintList(it) } })
    }

    private fun fetchRemoteIndicator(): Drawable? = try {
        MediaRouteButton::class.java.getDeclaredField("mRemoteIndicator").apply {
            isAccessible = true
        }.get(this) as? Drawable
    } catch (t: Throwable) {
        Log.w(TAG, "Cannot read remote indicator for tinting", t)
        null
    }
}
