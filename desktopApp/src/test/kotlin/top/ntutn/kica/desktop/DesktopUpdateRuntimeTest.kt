package top.ntutn.kica.desktop

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import top.ntutn.kica.update.UpdateDirectInstallResult
import top.ntutn.updater.LinuxDebFallbackReason
import top.ntutn.updater.LinuxDebInstallError
import top.ntutn.updater.LinuxDebInstallResult

class DesktopUpdateRuntimeTest {
    @Test
    fun automaticLatchIsProcessRuntimeOwnedAndPreferenceSurvivesRecreation() = runBlocking {
        val directory = Files.createTempDirectory("kica-update-runtime-test-")
        try {
            val runtime = DesktopUpdateRuntime(directory)
            assertTrue(runtime.autoCheckEnabled.value)
            assertTrue(runtime.claimAutomaticCheck())
            assertFalse(runtime.claimAutomaticCheck())
            runtime.setAutoCheckEnabled(false)
            assertFalse(runtime.autoCheckEnabled.value)
            runtime.close()
            val recreated = DesktopUpdateRuntime(directory)
            assertFalse(recreated.autoCheckEnabled.value)
            assertTrue(recreated.claimAutomaticCheck())
            assertEquals(DesktopBuildMetadata.versionCode, recreated.info.versionCode)
            assertEquals(DesktopBuildMetadata.versionName, recreated.info.versionName)
            if (!DesktopBuildMetadata.releaseBuild) {
                assertFalse(recreated.info.enabled)
                assertEquals(null, recreated.checker)
                assertEquals(null, recreated.downloader)
            }
            recreated.close()
        } finally {
            Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test
    fun linuxDebInstallResultMappingPreservesOutcomesAndFileMissingFlag() {
        assertEquals(
            UpdateDirectInstallResult.Installed("kica", "0.1.7"),
            mapLinuxDebInstallResult(LinuxDebInstallResult.Installed("kica", "0.1.7")),
        )
        assertEquals(
            UpdateDirectInstallResult.Cancelled,
            mapLinuxDebInstallResult(LinuxDebInstallResult.Cancelled),
        )
        val saved = mapLinuxDebInstallResult(
            LinuxDebInstallResult.SavedToDownloads("/home/test/Downloads/kica.deb", "kica.deb", LinuxDebFallbackReason.ElevationUnavailable),
        ) as UpdateDirectInstallResult.SavedToDownloads
        assertEquals("/home/test/Downloads/kica.deb", saved.savedPath)
        assertTrue(saved.message.contains("认证代理"))

        val missing = mapLinuxDebInstallResult(
            LinuxDebInstallResult.Failed(LinuxDebInstallError.FileUnavailable),
        ) as UpdateDirectInstallResult.Failed
        assertTrue(missing.fileMissing)

        val exitFailed = mapLinuxDebInstallResult(
            LinuxDebInstallResult.Failed(LinuxDebInstallError.InstallFailed, exitCode = 100),
        ) as UpdateDirectInstallResult.Failed
        assertFalse(exitFailed.fileMissing)
        assertTrue(exitFailed.message.contains("100"))
    }
}
