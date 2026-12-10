package com.music.myusiq.utils

/**
 * Folder whitelist / blacklist matching. Inputs must already be normalized and lowercased.
 */
object PathMatch {
    /** True when [path] is [root] itself or lies beneath it. "/a/Music" does not match "/a/Music Live". */
    fun isUnder(path: String, root: String): Boolean {
        val base = root.trimEnd('/').ifEmpty { "/" }
        if (base == "/") return path.startsWith('/')
        return path == base || path.startsWith("$base/")
    }

    /**
     * Absolute-path entries match on a folder boundary. Keyword entries from the exclusion
     * chips ("whatsapp audio", "voice recorder") keep substring semantics.
     */
    fun matchesExclusion(path: String, entry: String): Boolean =
        if (entry.startsWith("/")) isUnder(path, entry) else path.contains(entry)
}
