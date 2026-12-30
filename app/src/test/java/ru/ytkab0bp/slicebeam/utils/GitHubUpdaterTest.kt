package ru.ytkab0bp.slicebeam.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class GitHubUpdaterTest {
    @Test
    fun comparesNumericVersionComponentsInsteadOfLexicographically() {
        assertEquals(1, GitHubUpdater.compareVersions("0.8.10", "0.8.9"))
        assertEquals(-1, GitHubUpdater.compareVersions("0.9.0", "0.10.0"))
    }

    @Test
    fun treatsMissingTrailingComponentsAsZero() {
        assertEquals(0, GitHubUpdater.compareVersions("0.8", "v0.8.0"))
        assertEquals(0, GitHubUpdater.compareVersions("v1.2.0", "1.2"))
    }

    @Test
    fun ignoresBuildAndPrereleaseSuffixWhenComparingReleaseNumber() {
        assertEquals(0, GitHubUpdater.compareVersions("v0.8.404-beta+abc", "0.8.404"))
    }

    @Test
    fun invalidVersionDoesNotCompareAsANewerRelease() {
        assertEquals(-1, GitHubUpdater.compareVersions("not-a-version", "0.8.404"))
    }

    @Test
    fun suffixedReleaseTitlesCompareByNumber() {
        assertEquals(1, GitHubUpdater.compareVersions("1.6.10-beta", "1.6.9-beta"))
        assertEquals(0, GitHubUpdater.compareVersions("1.6.8-beta", "1.6.8-beta"))
    }

    @Test
    fun announcesEachNewerVersionOnce() {
        org.junit.Assert.assertTrue(UpdateNotice.isNews("1.6.20-beta", "1.6.19-beta", null))
        org.junit.Assert.assertTrue(UpdateNotice.isNews("1.6.21-beta", "1.6.19-beta", "1.6.20-beta"))
        org.junit.Assert.assertFalse(UpdateNotice.isNews("1.6.20-beta", "1.6.19-beta", "1.6.20-beta"))
        org.junit.Assert.assertFalse(UpdateNotice.isNews("1.6.19-beta", "1.6.19-beta", null))
    }

    @Test
    fun checksAgainWhileThePrintKeepsTheAppAlive() {
        val minute = 60_000L
        org.junit.Assert.assertTrue(GitHubUpdater.isDue(null, 0, false))
        org.junit.Assert.assertFalse(GitHubUpdater.isDue(0, 9 * minute, false))
        org.junit.Assert.assertTrue(GitHubUpdater.isDue(0, 10 * minute, false))
        org.junit.Assert.assertTrue(GitHubUpdater.isDue(0, minute, true))
    }
}
