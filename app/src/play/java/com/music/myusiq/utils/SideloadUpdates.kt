package com.music.myusiq.utils

import androidx.appcompat.app.AppCompatActivity

/**
 * Play channel: Google Play installs the updates, so this build has no updater,
 * no install permission and no update dialog. The sideload flavour replaces this
 * file with the real implementation.
 */
object SideloadUpdates {
    @Suppress("UNUSED_PARAMETER")
    fun check(activity: AppCompatActivity, automatic: Boolean) = Unit
}
