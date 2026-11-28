package com.music.myusiq.wear.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.music.myusiq.wear.R
import com.music.myusiq.wear.controller.WearMediaController

@Composable
fun WearQueueScreen(
    controller: WearMediaController,
    onBackToNowPlaying: () -> Unit
) {
    BackHandler {
        onBackToNowPlaying()
    }

    val queueItems by controller.queueItems.collectAsState()
    val currentIndex by controller.currentIndex.collectAsState()
    val accentColor by controller.accentColor.collectAsState()
    val columnState = rememberTransformingLazyColumnState()

    ScreenScaffold(scrollState = columnState) { contentPadding ->
        TransformingLazyColumn(
            state = columnState,
            contentPadding = contentPadding,
            flingBehavior = TransformingLazyColumnDefaults.snapFlingBehavior(columnState)
        ) {
            item {
                Button(
                    onClick = onBackToNowPlaying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    Text(text = stringResource(R.string.queue_back_to_player), style = MaterialTheme.typography.labelMedium)
                }
            }

            item {
                ListHeader {
                    Text(
                        text = stringResource(R.string.queue_header, queueItems.size),
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }

            if (queueItems.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.queue_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                items(queueItems.size) { index ->
                    val mediaItem = queueItems[index]
                    val title = mediaItem.mediaMetadata.title?.toString() ?: "Track $index"
                    val artist = mediaItem.mediaMetadata.artist?.toString() ?: "Unknown"
                    val isActive = index == currentIndex
                    val activeColors = if (accentColor != null) {
                        androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors(
                            containerColor = accentColor!!.copy(alpha = 0.45f),
                            contentColor = androidx.compose.ui.graphics.Color.White
                        )
                    } else {
                        androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors()
                    }

                    Button(
                        onClick = {
                            controller.skipToQueueItem(index)
                            onBackToNowPlaying()
                        },
                        colors = if (isActive) activeColors else androidx.wear.compose.material3.ButtonDefaults.buttonColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isActive) "▶ $title - $artist" else "$title - $artist",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item {
                Button(
                    onClick = onBackToNowPlaying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Text(text = stringResource(R.string.queue_back_button), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
