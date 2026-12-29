package ru.ytkab0bp.slicebeam.printer

/** Turns the stream of states into the few events worth a message. Free of Android so it can be tested. */
internal class Cc2PrintWatch {
    enum class Event { FINISHED, STOPPED, PAUSED, ERROR }

    private var active = false
    private var paused = false
    private var errors = emptySet<Int>()
    /** Set when the user paused or cancelled in the app; then there is nothing to report. */
    var expected = false

    fun onStatus(status: Cc2Status): Event? {
        // For example while the printer puts its own video together; the result comes afterwards.
        if (status.phase == Cc2Phase.BUSY) return null
        val wasActive = active
        val wasPaused = paused
        val known = errors
        active = status.phase.active
        paused = status.phase == Cc2Phase.PAUSED
        errors = status.errors.toSet()
        val event = when {
            wasActive && status.phase == Cc2Phase.FINISHED -> Event.FINISHED
            // Idle right after a print: the printer left the finished state before we looked again.
            wasActive && status.phase == Cc2Phase.IDLE -> if (status.progress >= 99) Event.FINISHED else Event.STOPPED
            wasActive && (status.phase == Cc2Phase.STOPPED || status.phase == Cc2Phase.EMERGENCY) -> Event.STOPPED
            active && (errors - known).isNotEmpty() -> Event.ERROR
            active && paused && !wasPaused && wasActive -> Event.PAUSED
            else -> null
        }
        if ((event == Event.STOPPED || event == Event.PAUSED) && expected) {
            expected = false
            return null
        }
        if (event == Event.FINISHED) expected = false
        return event
    }
}
