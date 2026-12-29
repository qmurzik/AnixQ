package ru.qmods.anixq.tv.data.ocr

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** Independent regressions: cancel a real UI request without pretending model failure or readiness. */
@OptIn(ExperimentalCoroutinesApi::class)
class OcrModelInstallEdgeTest {
    @Test fun cancelDuringDownloadWaitDoesNotEmitFalseTerminalStatusOrReinstall() = runTest {
        var requests = 0
        val statuses = mutableListOf<OcrModelStatus>()
        val port = object : OcrInstallPort {
            override suspend fun available() = false
            override suspend fun requestInstall(): InstallRequestAck {
                requests++
                return InstallRequestAck(11, false)
            }
            override suspend fun receive(): InstallEvent = awaitCancellation()
            override suspend fun verify() = false
        }
        val download = launch {
            prepareOcrModel(port, statuses::add, {testScheduler.currentTime})
        }
        runCurrent()
        assertTrue(statuses.any { it.phase == OcrModelPhase.PENDING })
        download.cancelAndJoin()
        assertTrue(download.isCancelled)
        assertEquals(1, requests)
        assertFalse("UI cancellation must not publish a terminal failure or success", statuses.any { it.terminal })
    }

    @Test fun cancelDuringInferenceVerificationDoesNotReportModelReady() = runTest {
        val statuses = mutableListOf<OcrModelStatus>()
        var verificationStarted = false
        val port = object : OcrInstallPort {
            override suspend fun available() = true
            override suspend fun requestInstall(): InstallRequestAck = error("Unexpected reinstall")
            override suspend fun receive(): InstallEvent = error("Unexpected install event")
            override suspend fun verify(): Boolean {
                verificationStarted = true
                return awaitCancellation()
            }
        }
        val verification = launch {
            prepareOcrModel(port, statuses::add, {testScheduler.currentTime})
        }
        runCurrent()
        assertTrue(verificationStarted)
        verification.cancelAndJoin()
        assertTrue(verification.isCancelled)
        assertFalse(statuses.any { it.terminal })
    }

    @Test fun progressIsFiniteClampedAndUnknownTotalsRemainIndeterminate() {
        fun progress(current:Long?, total:Long?):Float? =
            OcrModelStatus(OcrModelPhase.DOWNLOADING, "", current, total).progress
        assertEquals(0f, progress(-10,100)!!,0f)
        assertEquals(1f, progress(130,100)!!,0f)
        assertEquals(.5f, progress(50,100)!!,0f)
        assertEquals(1f, progress(Long.MAX_VALUE,100)!!,0f)
        assertNull(progress(42,0))
        assertNull(progress(42,-1))
        assertNull(progress(42,null))
        assertNull(progress(null,42))
    }
}
