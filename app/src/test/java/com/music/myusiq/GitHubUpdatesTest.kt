package com.music.myusiq

import com.music.myusiq.utils.GitHubUpdates
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdatesTest {
    @Test
    fun `newer versions are detected`() {
        assertTrue(GitHubUpdates.isNewerVersion("1.8.2", "1.9.0"))
        assertTrue(GitHubUpdates.isNewerVersion("1.9.0", "1.9.1"))
        assertTrue(GitHubUpdates.isNewerVersion("1.9.0", "2.0.0"))
    }

    @Test
    fun `same and older versions are rejected`() {
        assertFalse(GitHubUpdates.isNewerVersion("1.9.0", "1.9.0"))
        assertFalse(GitHubUpdates.isNewerVersion("1.9.1", "1.9.0"))
        assertFalse(GitHubUpdates.isNewerVersion("2.0.0", "1.9.9"))
    }

    @Test
    fun `v prefix and padded components are handled`() {
        assertTrue(GitHubUpdates.isNewerVersion("1.9.0", "v1.9.1"))
        assertTrue(GitHubUpdates.isNewerVersion("1.9", "1.9.1"))
        assertFalse(GitHubUpdates.isNewerVersion("1.9.1", "1.9"))
    }

    @Test
    fun `unparseable input never reports an update`() {
        assertFalse(GitHubUpdates.isNewerVersion("", "1.9.0"))
        assertFalse(GitHubUpdates.isNewerVersion("1.9.0", ""))
        assertFalse(GitHubUpdates.isNewerVersion("1.9.0", "abc"))
        assertFalse(GitHubUpdates.isNewerVersion("abc", "v1.9.0"))
    }
}
