package com.music.myusiq.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.google.common.collect.ImmutableList
import com.music.myusiq.R
import com.music.myusiq.ui.MainActivity
import java.io.InputStream

/**
 * Builds the media notification: a transport card with artwork and the three
 * play controls.
 *
 * Media3's own provider makes its channel with LOW importance, which several
 * phone brands keep out of the shade. This provider owns its channel with
 * DEFAULT importance, so the card appears at a normal level.
 */
@OptIn(UnstableApi::class)
class MediaCardNotificationProvider(
    private val context: Context,
) : MediaNotification.Provider {

    override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo =
        MediaNotification.Provider.NotificationChannelInfo(
            CHANNEL_ID,
            context.getString(R.string.playback_channel_name),
        )

    /** No custom buttons in the card, so nothing to handle here. */
    override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean = false

    override fun createNotification(
        session: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
    ): MediaNotification {
        ensureChannel()

        val player = session.player
        val metadata = player.mediaMetadata
        val isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        val title = metadata.title ?: context.getString(R.string.app_name)
        val artist = metadata.artist ?: ""

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note_2)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(openAppIntent())
            .setDeleteIntent(actionFactory.createNotificationDismissalIntent(session))
            .setOnlyAlertOnce(true)
            .setOngoing(isPlaying)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(
                actionFactory.createMediaAction(
                    session,
                    icon(R.drawable.ic_prev),
                    context.getString(R.string.notif_previous),
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                )
            )
            .addAction(
                actionFactory.createMediaAction(
                    session,
                    icon(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    context.getString(if (isPlaying) R.string.notif_pause else R.string.notif_play),
                    Player.COMMAND_PLAY_PAUSE,
                )
            )
            .addAction(
                actionFactory.createMediaAction(
                    session,
                    icon(R.drawable.ic_next),
                    context.getString(R.string.next),
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                )
            )
            .setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        artwork(metadata)?.let { builder.setLargeIcon(it) }

        return MediaNotification(DEFAULT_ID, builder.build())
    }

    private fun icon(resId: Int) = IconCompat.createWithResource(context, resId)

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.playback_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.playback_channel_description)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    /** Artwork for the card; the last one is kept so a slider drag cannot flood the decoder. */
    private fun artwork(metadata: MediaMetadata): Bitmap? {
        val data = metadata.artworkData
        if (data != null && data.isNotEmpty()) {
            return decode { BitmapFactory.decodeByteArray(data, 0, data.size, it) }
        }
        val uri = metadata.artworkUri ?: return null
        val key = uri.toString()
        if (key == cachedKey) return cachedBitmap
        val bitmap = decode { options ->
            context.contentResolver.openInputStream(uri)?.use { stream -> decodeStream(stream, options) }
        }
        cachedKey = key
        cachedBitmap = bitmap
        return bitmap
    }

    private fun decode(reader: (BitmapFactory.Options) -> Bitmap?): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        reader(bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_ART_PX)
        }
        reader(options)
    } catch (e: Exception) {
        Log.w(TAG, "Notification artwork could not be read", e)
        null
    }

    private fun decodeStream(stream: InputStream, options: BitmapFactory.Options): Bitmap? =
        stream.use { BitmapFactory.decodeStream(it, null, options) }

    private fun sampleSize(width: Int, height: Int, max: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (w / 2 >= max && h / 2 >= max) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return if (width <= 0 || height <= 0) 1 else sample
    }

    companion object {
        const val TAG = "MediaCard"
        const val CHANNEL_ID = "myusiq_playback"
        private const val MAX_ART_PX = 512

        /** Same id Media3 uses, so the widget placeholder is replaced, not doubled. */
        val DEFAULT_ID = DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID

        var cachedKey: String? = null
        var cachedBitmap: Bitmap? = null
    }
}
