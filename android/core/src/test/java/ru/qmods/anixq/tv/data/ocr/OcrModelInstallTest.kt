package ru.qmods.anixq.tv.data.ocr

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OcrModelInstallTest {
    private class Fake : OcrInstallPort {
        var ready = false
        var working = true
        var requests = 0
        var verifications = 0
        var error: Int? = null
        val events = Channel<InstallEvent>(Channel.UNLIMITED)
        override suspend fun available(): Boolean = ready
        override suspend fun requestInstall(): InstallRequestAck {
            requests++
            error?.let { throw OcrInstallException(it) }
            return InstallRequestAck(7, false)
        }
        override suspend fun receive() = events.receive()
        override suspend fun verify(): Boolean { verifications++; return working }
    }

    @Test fun readyModelIsProbedWithoutDownloading() = runTest {
        val port = Fake().apply { ready = true }
        val statuses = mutableListOf<OcrModelStatus>()
        assertTrue(prepareOcrModel(port, statuses::add, {testScheduler.currentTime}))
        assertEquals(0, port.requests)
        assertEquals(1, port.verifications)
        assertEquals(listOf(OcrModelPhase.CHECKING, OcrModelPhase.INSTALLING, OcrModelPhase.READY), statuses.map { it.phase })
    }

    @Test fun downloadProgressPauseAndAvailabilityAreObserved() = runTest {
        val port = Fake()
        val statuses = mutableListOf<OcrModelStatus>()
        launch {
            delay(10); port.events.send(InstallEvent(8, InstallEventKind.FAILED, error=46001)) // unrelated session
            delay(10); port.events.send(InstallEvent(7, InstallEventKind.DOWNLOADING, 20, 100))
            delay(10); port.events.send(InstallEvent(7, InstallEventKind.PAUSED, 20, 100))
            delay(10); port.events.send(InstallEvent(7, InstallEventKind.DOWNLOADING, 90, 100))
            delay(10); port.events.send(InstallEvent(7, InstallEventKind.COMPLETED, 100, 100))
            delay(80); port.ready = true // completion callback precedes actual model availability
        }
        assertTrue(prepareOcrModel(port, statuses::add, {testScheduler.currentTime}, 1000, 100, 40))
        assertEquals(1, port.requests)
        assertEquals(1, port.verifications)
        assertTrue(statuses.any { it.phase == OcrModelPhase.DOWNLOADING && it.progress == .2f })
        assertTrue(statuses.any { it.phase == OcrModelPhase.PAUSED })
        assertEquals(OcrModelPhase.READY, statuses.last().phase)
        assertFalse(statuses.any { it.phase == OcrModelPhase.FAILED })
    }

    @Test fun sdkFailureStopsRatherThanPollForever() = runTest {
        val port = Fake()
        val statuses = mutableListOf<OcrModelStatus>()
        launch { delay(10); port.events.send(InstallEvent(7, InstallEventKind.FAILED, error=46004)) }
        assertFalse(prepareOcrModel(port, statuses::add, {testScheduler.currentTime}, 1000, 100, 50))
        assertEquals(OcrModelPhase.FAILED,statuses.last().phase)
        assertTrue(statuses.last().message.contains("Wi-Fi"))
        assertEquals(1,port.requests)
    }

    @Test fun requestErrorHasActionableMessage() = runTest {
        val port = Fake().apply { error=46003 }
        val statuses = mutableListOf<OcrModelStatus>()
        assertFalse(prepareOcrModel(port,statuses::add,{testScheduler.currentTime},100,20,10))
        assertTrue(statuses.last().message.contains("места"))
    }

    @Test fun noEventsTimesOutThenExplicitRetryWorks() = runTest {
        val port = Fake()
        val statuses = mutableListOf<OcrModelStatus>()
        assertFalse(prepareOcrModel(port,statuses::add,{testScheduler.currentTime},100,20,10))
        assertTrue(statuses.last().message.contains("Повторите"))
        assertEquals(1,port.requests)
        // Play services may finish independently after the UI timeout; retry checks actual readiness.
        port.ready=true
        assertTrue(prepareOcrModel(port,statuses::add,{testScheduler.currentTime},100,20,10))
        assertEquals(1,port.requests)
        assertEquals(OcrModelPhase.READY,statuses.last().phase)
    }

    @Test fun falseReadyFromModuleApiRequiresActualLocalInference() = runTest {
        val port = Fake().apply { ready=true; working=false }
        val statuses = mutableListOf<OcrModelStatus>()
        assertFalse(prepareOcrModel(port,statuses::add,{testScheduler.currentTime},100,20,10))
        assertEquals(OcrModelPhase.FAILED,statuses.last().phase)
        assertEquals(0,port.requests)
        port.working=true
        assertTrue(prepareOcrModel(port,statuses::add,{testScheduler.currentTime},100,20,10))
        assertEquals(2,port.verifications)
    }
}
