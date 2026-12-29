package ru.ytkab0bp.slicebeam.printer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.ytkab0bp.slicebeam.printer.Cc2PrintWatch.Event
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

class Cc2PrintWatchTest {
    private fun status(phase: Cc2Phase, progress: Int = 50, errors: List<Int> = emptyList()) =
        Cc2Status(phase, "a.gcode", "job", progress, 3, 0, 60, 200, 200, 60, 60, 30, true, errors)

    @Test fun finishIsReportedOnceAndOnlyAfterAPrint() {
        val watch = Cc2PrintWatch()
        assertNull(watch.onStatus(status(Cc2Phase.FINISHED)))
        assertNull(watch.onStatus(status(Cc2Phase.PRINTING)))
        assertNull(watch.onStatus(status(Cc2Phase.BUSY)))
        assertEquals(Event.FINISHED, watch.onStatus(status(Cc2Phase.FINISHED)))
        assertNull(watch.onStatus(status(Cc2Phase.FINISHED)))
        assertNull(watch.onStatus(status(Cc2Phase.IDLE)))
    }

    @Test fun missedEndIsJudgedByProgress() {
        val done = Cc2PrintWatch().apply { onStatus(status(Cc2Phase.PRINTING)) }
        assertEquals(Event.FINISHED, done.onStatus(status(Cc2Phase.IDLE, 100)))
        val broken = Cc2PrintWatch().apply { onStatus(status(Cc2Phase.PRINTING)) }
        assertEquals(Event.STOPPED, broken.onStatus(status(Cc2Phase.IDLE, 0)))
    }

    @Test fun ownPauseIsNotReportedButThePrintersIs() {
        val watch = Cc2PrintWatch()
        watch.onStatus(status(Cc2Phase.PRINTING))
        watch.expected = true
        assertNull(watch.onStatus(status(Cc2Phase.PAUSED)))
        assertNull(watch.onStatus(status(Cc2Phase.PRINTING)))
        assertEquals(Event.PAUSED, watch.onStatus(status(Cc2Phase.PAUSED)))
        assertEquals(Event.ERROR, watch.onStatus(status(Cc2Phase.PAUSED, errors = listOf(109))))
        assertNull(watch.onStatus(status(Cc2Phase.PAUSED, errors = listOf(109))))
    }

    @Test fun cameraProblemsAreToldApart() {
        assertEquals(Cc2Camera.Problem.MISSING, Cc2Camera.problemOf(ConnectException(), false))
        assertEquals(Cc2Camera.Problem.REFUSED, Cc2Camera.problemOf(ConnectException(), true))
        assertEquals(Cc2Camera.Problem.NO_FRAMES, Cc2Camera.problemOf(SocketTimeoutException(), null))
        assertEquals(Cc2Camera.Problem.NO_FRAMES, Cc2Camera.problemOf(IOException(), null))
        val json = JsonParser.parseString("{\"external_device\":{\"camera\":true}}").asJsonObject
        assertEquals(true, Cc2Status.from(json).camera)
        assertNull(Cc2Status.from(JsonParser.parseString("{}").asJsonObject).camera)
    }

    @Test fun cameraAddressMustBelongToThePrinter() {
        assertEquals("/?action=stream", Cc2Camera.pathFrom("http://10.0.0.5:8080/?action=stream", "10.0.0.5"))
        assertNull(Cc2Camera.pathFrom("http://evil.example:8080/?action=stream", "10.0.0.5"))
        assertNull(Cc2Camera.pathFrom("http://10.0.0.5:80/x", "10.0.0.5"))
        assertNull(Cc2Camera.pathFrom(null, "10.0.0.5"))
    }

    @Test fun videoSpeedAndColours() {
        assertEquals(listOf(6, 21, 30), listOf(12, 218, 982).map(TimelapseEncoder::framesPerSecond))
        assertEquals(listOf(235, 128, 128), listOf(0xffffff).flatMap { listOf(TimelapseEncoder.luma(it), TimelapseEncoder.blue(it), TimelapseEncoder.red(it)) })
        assertEquals(listOf(82, 90, 240), listOf(0xff0000).flatMap { listOf(TimelapseEncoder.luma(it), TimelapseEncoder.blue(it), TimelapseEncoder.red(it)) })
        assertEquals(16, TimelapseEncoder.luma(0))
    }
}
