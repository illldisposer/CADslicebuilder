package ru.ytkab0bp.slicebeam.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FireworkTest {
    private fun at(text: String) = Instant.parse(text).toEpochMilli()

    @Test fun everybodySeesItInTheFirstWeekAndLaterOnlyWhoUpdates() {
        assertTrue(Firework.shouldShow(500, updated = true, now = at("2027-01-07T22:00:00Z")))
        assertTrue(Firework.shouldShow(0, updated = false, now = at("2027-01-03T12:00:00Z")))
        assertFalse(Firework.shouldShow(501, updated = true, now = at("2027-01-07T23:00:01Z")))
        assertFalse(Firework.shouldShow(0, updated = false, now = at("2027-02-01T12:00:00Z")))
        assertTrue(Firework.shouldShow(0, updated = true, now = at("2027-02-01T12:00:00Z")))
    }
}
