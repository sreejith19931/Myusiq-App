package com.music.myusiq

import com.music.myusiq.utils.PathMatch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PathMatchTest {
    @Test
    fun `absolute entries match on folder boundaries only`() {
        assertTrue(PathMatch.isUnder("/storage/emulated/0/music", "/storage/emulated/0/music"))
        assertTrue(PathMatch.isUnder("/storage/emulated/0/music/rock", "/storage/emulated/0/music/"))
        assertTrue(PathMatch.isUnder("/storage/emulated/0/music", "/"))
        assertFalse(PathMatch.isUnder("/storage/emulated/0/music live", "/storage/emulated/0/music"))
        assertFalse(PathMatch.isUnder("/storage/emulated/0/android/media/x/music", "/storage/emulated/0/music"))
    }

    @Test
    fun `absolute exclusions do not hit sibling folders`() {
        assertTrue(PathMatch.matchesExclusion("/storage/emulated/0/podcasts/news", "/storage/emulated/0/podcasts"))
        assertFalse(PathMatch.matchesExclusion("/storage/emulated/0/podcasts2", "/storage/emulated/0/podcasts"))
    }

    @Test
    fun `keyword exclusions keep substring semantics`() {
        assertTrue(PathMatch.matchesExclusion("/storage/emulated/0/whatsapp media/whatsapp audio", "whatsapp audio"))
        assertFalse(PathMatch.matchesExclusion("/storage/emulated/0/music", "whatsapp audio"))
    }
}
