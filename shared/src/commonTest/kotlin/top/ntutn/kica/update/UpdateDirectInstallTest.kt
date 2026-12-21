package top.ntutn.kica.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import top.ntutn.updater.DownloadResult
import top.ntutn.updater.DownloadedFile

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateDirectInstallTest {
    @Test
    fun cancelledInstallCanRetryAndInstalledBecomesTerminalForInstall() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeUpdateRuntime(directDesktopInstall = true)
        val gate = CompletableDeferred<UpdateDirectInstallResult>()
        runtime.installBlock = {
            if (runtime.installCalls == 1) UpdateDirectInstallResult.Cancelled
            else gate.await()
        }
        val store = UpdateStore(runtime, dispatcher, backgroundScope)
        try {
            store.check(); runCurrent()
            store.download(); runCurrent()

            store.startDirectInstall(); runCurrent()
            assertEquals(UpdateDirectInstallState.Cancelled, store.state.value.directInstall)

            store.startDirectInstall(); runCurrent()
            assertEquals(UpdateDirectInstallState.Installing, store.state.value.directInstall)
            // Recheck and redownload must not interrupt an active system install.
            store.check(); store.redownload(); runCurrent()
            assertEquals(1, runtime.checks)
            assertEquals(1, runtime.downloads)

            gate.complete(UpdateDirectInstallResult.Installed("kica", "0.1.4"))
            runCurrent()
            assertEquals(UpdateDirectInstallState.Installed("kica", "0.1.4"), store.state.value.directInstall)

            store.startDirectInstall(); runCurrent()
            assertEquals(2, runtime.installCalls)
        } finally {
            store.close()
        }
    }

    @Test
    fun missingFileReportsFailureAndRedownloadResetsInstallState() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeUpdateRuntime(directDesktopInstall = true)
        val missingFile = object : DownloadedFile by FakeUpdateFile("/tmp/kica.deb") {
            override suspend fun exists(): Boolean = false
        }
        runtime.downloadBlock = { DownloadResult.Completed(missingFile) }
        val store = UpdateStore(runtime, dispatcher, backgroundScope)
        try {
            store.check(); runCurrent()
            store.download(); runCurrent()

            store.startDirectInstall(); runCurrent()
            val failed = store.state.value.directInstall as UpdateDirectInstallState.Failed
            assertTrue(failed.fileMissing)
            assertEquals(0, runtime.installCalls)

            runtime.downloadBlock = { DownloadResult.Completed(FakeUpdateFile("/tmp/kica-fresh.deb")) }
            store.redownload(); runCurrent()
            assertEquals(2, runtime.downloads)
            assertEquals(UpdateDirectInstallState.Idle, store.state.value.directInstall)
        } finally {
            store.close()
        }
    }

    @Test
    fun savedToDownloadsFallbackStoresTargetPath() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeUpdateRuntime(directDesktopInstall = true)
        runtime.installBlock = {
            UpdateDirectInstallResult.SavedToDownloads("/home/user/Downloads/kica.deb", "kica.deb", "fallback")
        }
        val store = UpdateStore(runtime, dispatcher, backgroundScope)
        try {
            store.check(); runCurrent()
            store.download(); runCurrent()
            store.startDirectInstall(); runCurrent()
            assertEquals(
                UpdateDirectInstallState.SavedToDownloads("/home/user/Downloads/kica.deb", "kica.deb", "fallback"),
                store.state.value.directInstall,
            )
        } finally {
            store.close()
        }
    }
}
