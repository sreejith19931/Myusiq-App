package com.music.myusiq

import com.music.myusiq.service.QueueCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backend item 14: the saved queue used to be joined with "|", so a file name
 * that contains a pipe split into two wrong paths. It is encoded now, and the
 * old form is still readable after the upgrade.
 */
class PlaybackQueueCodecTest {

    @Test
    fun `a path with a pipe survives the round trip`() {
        val original = listOf(
            "/storage/emulated/0/Music/Artist/Song | Live.mp3",
            "/storage/emulated/0/Music/Second.mp3",
        )

        assertEquals(original, QueueCodec.decode(QueueCodec.encode(original)))
    }

    @Test
    fun `a quote and a backslash survive the round trip`() {
        val original = listOf("/storage/emulated/0/Music/Say \"hi\" \\ bye.mp3")

        assertEquals(original, QueueCodec.decode(QueueCodec.encode(original)))
    }

    @Test
    fun `the old pipe form still loads once`() {
        val legacy = "/storage/emulated/0/Music/A.mp3|/storage/emulated/0/Music/B.mp3"

        assertEquals(
            listOf("/storage/emulated/0/Music/A.mp3", "/storage/emulated/0/Music/B.mp3"),
            QueueCodec.decode(legacy),
        )
    }

    @Test
    fun `an empty or broken value gives an empty queue`() {
        assertTrue(QueueCodec.decode("").isEmpty())
        assertTrue(QueueCodec.decode("[]").isEmpty())
        assertTrue(QueueCodec.decode("[not closed").isEmpty())
    }
}
