package top.ntutn.kica.update

import kotlinx.coroutines.flow.StateFlow
import top.ntutn.updater.BrowserOpener
import top.ntutn.updater.DownloadedFile
import top.ntutn.updater.UpdateChecker
import top.ntutn.updater.UpdateDownloader

/** Platform/application-owned resources. Never retains an Activity or Window. */
interface UpdateRuntime {
    val info: UpdateAppInfo
    val checker: UpdateChecker?
    val downloader: UpdateDownloader?
    val browser: BrowserOpener?
    val autoCheckEnabled: StateFlow<Boolean>
    suspend fun setAutoCheckEnabled(enabled: Boolean)

    /** Application/process latch, independent of Activity recreation and login sessions. */
    fun claimAutomaticCheck(): Boolean

    /** Desktop Windows moves the completed SDK file to Downloads; Android and Linux DEB keep the SDK handle. */
    suspend fun exportDownload(file: DownloadedFile): DownloadedFile

    /** Direct in-app installer for supported desktop targets (currently Linux DEB via SDK). */
    suspend fun installDownloaded(file: DownloadedFile): UpdateDirectInstallResult =
        UpdateDirectInstallResult.Failed("当前平台不支持直接安装更新。")

    /** Final application shutdown only, not a settings page or Activity recreation. */
    suspend fun close()
}

data class UpdateAppInfo(
    val versionCode: Long,
    val versionName: String,
    val targetLabel: String,
    val android: Boolean,
    val enabled: Boolean,
    val disabledReason: String? = null,
    val directDesktopInstall: Boolean = false,
)

enum class UpdateInstallResult { Dispatched, PermissionRequired, Failed }

sealed interface UpdateDirectInstallResult {
    data class Installed(val packageName: String, val installedVersion: String) : UpdateDirectInstallResult
    data object Cancelled : UpdateDirectInstallResult
    data class SavedToDownloads(val savedPath: String, val fileName: String, val message: String) : UpdateDirectInstallResult
    data class Failed(val message: String, val fileMissing: Boolean = false) : UpdateDirectInstallResult
}

enum class UpdateInstallSessionState {
    Installing, UserActionRequired, Confirming, Succeeded, Failed;

    val terminal: Boolean get() = this == Succeeded || this == Failed
}

data class UpdateInstallSessionStatus(
    val sessionId: Int,
    val versionCode: Long,
    val state: UpdateInstallSessionState,
    val acknowledged: Boolean = false,
)

/** Current foreground host callbacks; never retained by an application service or Store. */
class UpdateHostActions(
    val install: suspend (DownloadedFile) -> UpdateInstallResult = { UpdateInstallResult.Failed },
    val openInstallSettings: () -> Boolean = { false },
    val exitForManualInstall: () -> Unit = {},
    val openDirectory: suspend (String) -> Boolean = { false },
    val installSession: UpdateInstallSessionStatus? = null,
    val continueInstall: suspend () -> UpdateInstallResult = { UpdateInstallResult.Failed },
    val cancelInstall: suspend (Int) -> UpdateInstallResult = { UpdateInstallResult.Failed },
    val acknowledgeInstall: suspend (UpdateInstallSessionStatus) -> Boolean = { true },
)
