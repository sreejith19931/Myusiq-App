package com.music.myusiq.utils

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.music.myusiq.R

/**
 * Shows the "What's New" card once per version code: on the first launch after
 * an update, and never again for that version. Settings can open it again.
 */
object ChangelogManager {

    private const val PREFS_NAME = "myusiq_changelog_prefs"
    private const val KEY_LAST_VERSION_CODE = "last_seen_version_code"

    /** One icon per change, in the same order as the two string arrays. */
    private val ITEM_ICONS = intArrayOf(
        R.drawable.ic_play,
        R.drawable.ic_history,
        R.drawable.ic_playlist,
        R.drawable.ic_refresh,
        R.drawable.ic_folder,
        R.drawable.ic_search,
        R.drawable.ic_palette,
        R.drawable.ic_edit,
    )

    var isChangelogShowing: Boolean = false
        private set

    private val dismissedListeners = mutableListOf<() -> Unit>()

    fun addOnDismissListener(listener: () -> Unit) {
        if (!isChangelogShowing) {
            listener()
        } else {
            dismissedListeners.add(listener)
        }
    }

    /** Opens the card from Settings, even when this version was already seen. */
    fun showChangelog(activity: Activity) = checkAndShowChangelog(activity, forceShow = true)

    fun checkAndShowChangelog(activity: Activity, forceShow: Boolean = false) {
        val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastSeenVersionCode = prefs.getInt(KEY_LAST_VERSION_CODE, 0)

        var currentVersionCode = 0
        var currentVersionName = ""
        try {
            val pInfo = activity.packageManager.getPackageInfo(activity.packageName, 0)
            currentVersionCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                pInfo.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode
            }
            currentVersionName = pInfo.versionName ?: ""
        } catch (_: Exception) {}

        val isBetaBuild = currentVersionName.contains("beta", ignoreCase = true) ||
            activity.packageName.endsWith(".beta")

        if (!forceShow && lastSeenVersionCode == currentVersionCode) {
            return
        }

        isChangelogShowing = true

        val inflater = LayoutInflater.from(activity)
        val dialogView = inflater.inflate(R.layout.dialog_changelog, null)

        val tvTitle = dialogView.findViewById<TextView>(R.id.tvChangelogTitle)
        val tvSub = dialogView.findViewById<TextView>(R.id.tvChangelogSub)
        val items = dialogView.findViewById<LinearLayout>(R.id.changelogItems)
        val btnGotIt = dialogView.findViewById<MaterialButton>(R.id.btnChangelogGotIt)

        tvTitle.text = activity.getString(
            if (isBetaBuild) R.string.whats_new_title_beta else R.string.whats_new_title
        )
        tvSub.text = activity.getString(R.string.whats_new_version, currentVersionName)

        val titles = activity.resources.getStringArray(R.array.whats_new_titles)
        val descriptions = activity.resources.getStringArray(R.array.whats_new_descriptions)

        items.removeAllViews()
        titles.forEachIndexed { index, title ->
            val icon = ITEM_ICONS.getOrElse(index) { R.drawable.ic_edit }
            val description = descriptions.getOrElse(index) { "" }
            items.addView(buildRow(activity, icon, title, description))
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(dialogView)
            .create()

        dialog.setOnDismissListener {
            isChangelogShowing = false
            prefs.edit { putInt(KEY_LAST_VERSION_CODE, currentVersionCode) }
            val listeners = dismissedListeners.toList()
            dismissedListeners.clear()
            listeners.forEach { it() }
        }

        btnGotIt.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    /** One change per row, in the same shape as the older What's New card. */
    private fun buildRow(activity: Activity, iconRes: Int, title: String, description: String): View {
        val density = activity.resources.displayMetrics.density
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = (12 * density).toInt() }
        }

        val icon = ImageView(activity).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(themeColor(activity, androidx.appcompat.R.attr.colorPrimary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams((24 * density).toInt(), (24 * density).toInt())
        }

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { marginStart = (12 * density).toInt() }
        }

        val titleView = TextView(activity).apply {
            text = title
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            setTypeface(typeface, Typeface.BOLD)
        }

        val descriptionView = TextView(activity).apply {
            text = description
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(themeColor(activity, android.R.attr.textColorSecondary))
        }

        column.addView(titleView)
        column.addView(descriptionView)
        row.addView(icon)
        row.addView(column)
        return row
    }

    private fun themeColor(activity: Activity, attr: Int): Int {
        val value = TypedValue()
        activity.theme.resolveAttribute(attr, value, true)
        return ContextCompat.getColor(activity, value.resourceId)
    }
}
