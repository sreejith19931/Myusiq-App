package com.music.myusiq

import com.music.myusiq.service.MoodWorkPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backend item 7: no worker may retry or reschedule forever.
 * The caps live in [MoodWorkPolicy] so they can be checked without the
 * WorkManager test runtime.
 */
class MoodClassificationWorkerTest {

    @Test
    fun `retries stop at the cap`() {
        for (attempt in 0 until MoodWorkPolicy.MAX_RETRIES) {
            assertTrue("attempt $attempt should retry", MoodWorkPolicy.shouldRetry(attempt))
        }
        assertFalse(MoodWorkPolicy.shouldRetry(MoodWorkPolicy.MAX_RETRIES))
        assertFalse(MoodWorkPolicy.shouldRetry(MoodWorkPolicy.MAX_RETRIES + 10))
    }

    @Test
    fun `follow up chain has a last pass`() {
        assertEquals(1, MoodWorkPolicy.nextPass(0))
        assertEquals(
            MoodWorkPolicy.MAX_PASSES - 1,
            MoodWorkPolicy.nextPass(MoodWorkPolicy.MAX_PASSES - 2),
        )
        assertNull(MoodWorkPolicy.nextPass(MoodWorkPolicy.MAX_PASSES - 1))
        assertNull(MoodWorkPolicy.nextPass(MoodWorkPolicy.MAX_PASSES))
        assertNull(MoodWorkPolicy.nextPass(MoodWorkPolicy.MAX_PASSES + 3))
    }
}
