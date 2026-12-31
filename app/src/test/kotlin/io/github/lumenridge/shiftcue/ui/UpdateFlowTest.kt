package io.github.lumenridge.shiftcue.ui

import io.github.lumenridge.shiftcue.data.DownloadError
import io.github.lumenridge.shiftcue.data.DownloadFailure
import io.github.lumenridge.shiftcue.domain.update.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class UpdateFlowTest {
    private val release = Release("v1.1.0", "更新", "", "https://github.com/lumen-ridge-4829/ShiftCue/releases",
        ReleaseAsset("test.apk", "https://example.org/a", 100), null)

    @Test fun optInDownloadThenGrantAndResumeDoesNotAutomaticallyInstallTwice() = runBlocking {
        var checks = 0
        var downloads = 0
        var allowed = false
        var saved: String? = null
        val flow = UpdateFlow(this, { checks++; UpdateResult.Available(release) }, { _, progress ->
            downloads++
            progress(100, 100)
        }, { allowed }, { saved = it })
        assertEquals(UpdateState.Idle, flow.state.value)
        assertEquals(0, checks)
        flow.check()
        yield()
        assertEquals(UpdateState.Offer(release), flow.state.value)
        assertEquals(0, downloads)
        flow.download()
        yield()
        assertEquals(UpdateState.Ready(release.tag, InstallStep.ASK), flow.state.value)
        assertEquals(release.tag, saved)
        flow.awaitUser()
        allowed = true
        assertEquals(UpdateState.Ready(release.tag, InstallStep.CONTINUE), flow.state.value)
        flow.resumeInstall()
        assertEquals(UpdateState.Ready(release.tag, InstallStep.LAUNCH), flow.state.value)
        flow.awaitUser()
        assertEquals(1, downloads)
        assertEquals(1, checks)
    }

    @Test fun duplicateTapsAndCancellationLeaveNoPendingInstall() = runBlocking {
        val flow = UpdateFlow(this, { UpdateResult.Available(release) }, { _, progress ->
            progress(40, 100)
            awaitCancellation()
        }, { true }, { assertNull(it) })
        flow.check()
        yield()
        flow.download()
        flow.download()
        yield()
        assertEquals(UpdateState.Downloading(40, 100), flow.state.value)
        flow.cancel()
        yield()
        assertEquals(UpdateState.Offer(release), flow.state.value)
    }

    @Test fun invalidDownloadCannotRequestInstallation() = runBlocking {
        val flow = UpdateFlow(this, { UpdateResult.Available(release) }, { _, _ ->
            throw DownloadFailure(DownloadError.CHECKSUM_MISMATCH)
        }, { fail("unexpected permission request"); true }, { assertNull(it) })
        flow.check()
        yield()
        flow.download()
        yield()
        assertEquals(
            UpdateState.Failure(UpdateError.Download(DownloadError.CHECKSUM_MISMATCH), release.htmlUrl),
            flow.state.value,
        )
    }

    @Test fun noAssetCannotStartTransfer() = runBlocking {
        val flow = UpdateFlow(this, { UpdateResult.Available(release.copy(apk = null)) },
            { _, _ -> fail("unexpected transfer") }, { false }, {})
        flow.check()
        yield()
        flow.download()
        assertTrue(flow.state.value is UpdateState.Offer)
    }
}
