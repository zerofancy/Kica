package top.ntutn.kica.desktop

import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.ntutn.kica.update.UpdateAppInfo
import top.ntutn.kica.update.UpdateDirectInstallResult
import top.ntutn.kica.update.UpdateRuntime
import top.ntutn.updater.DownloadedFile
import top.ntutn.updater.LinuxDebFallbackReason
import top.ntutn.updater.LinuxDebInstallError
import top.ntutn.updater.LinuxDebInstallOptions
import top.ntutn.updater.LinuxDebInstallResult
import top.ntutn.updater.TargetDetection
import top.ntutn.updater.UpdateVersion
import top.ntutn.updater.UpdaterConfig
import top.ntutn.updater.createDesktopBrowserOpener
import top.ntutn.updater.createDesktopUpdateDownloader
import top.ntutn.updater.createUpdateChecker
import top.ntutn.updater.detectUpdateTarget
import top.ntutn.updater.requestLinuxDebUpdateInstall

internal class DesktopUpdateRuntime(private val dataDirectory: Path) : UpdateRuntime {
    private val automaticClaimed = AtomicBoolean(false)
    private val exports = Mutex()
    private var closed = false // Protected by exports; close also waits for final disk publication.
    private val preferencesFile = dataDirectory.resolve("update-preferences.properties")
    private val autoCheck = MutableStateFlow(runCatching {
        val preferences = Properties()
        if (Files.isRegularFile(preferencesFile)) Files.newInputStream(preferencesFile).use(preferences::load)
        preferences.getProperty("automatic", "true").toBooleanStrictOrNull() ?: true
    }.getOrDefault(true))
    override val autoCheckEnabled = autoCheck.asStateFlow()
    private val target = (detectUpdateTarget() as? TargetDetection.Supported)?.target
    private val directLinuxDeb = DesktopBuildMetadata.os == "Linux" && DesktopBuildMetadata.packageType == "deb"
    private val reason = when {
        !DesktopBuildMetadata.releaseBuild -> "开发运行或未知安装来源，默认禁用生产更新"
        target == null -> "此桌面进程架构暂不支持更新"
        target.os.name != DesktopBuildMetadata.os || target.arch.name != DesktopBuildMetadata.arch ->
            "当前进程与安装包平台或架构不一致，无法安全检查更新"
        !(directLinuxDeb || (DesktopBuildMetadata.os == "Windows" && DesktopBuildMetadata.packageType == "exe")) ->
            "此安装包类型暂不支持更新"
        else -> null
    }
    override val info = UpdateAppInfo(
        DesktopBuildMetadata.versionCode, DesktopBuildMetadata.versionName,
        "${DesktopBuildMetadata.os} / ${DesktopBuildMetadata.arch} / ${DesktopBuildMetadata.packageType}",
        android = false, enabled = reason == null, disabledReason = reason,
        directDesktopInstall = directLinuxDeb,
    )
    override val checker = if (info.enabled) createUpdateChecker(
        UpdaterConfig(
            "https://zp.ntutn.top", "kica", UpdateVersion(info.versionCode, info.versionName),
            target!!, DesktopBuildMetadata.packageType,
        ),
    ) else null
    override val downloader = if (info.enabled) {
        createDesktopUpdateDownloader(dataDirectory.resolve("updates").toFile())
    } else null
    override val browser = if (info.enabled) createDesktopBrowserOpener() else null

    override suspend fun setAutoCheckEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        Files.createDirectories(dataDirectory)
        val preferences = Properties().apply { setProperty("automatic", enabled.toString()) }
        val temporary = Files.createTempFile(dataDirectory, ".update-preferences-", ".tmp")
        try {
            Files.newOutputStream(temporary).use { preferences.store(it, "Application update preference") }
            try {
                Files.move(temporary, preferencesFile, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary, preferencesFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            autoCheck.value = enabled
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    override fun claimAutomaticCheck() = automaticClaimed.compareAndSet(false, true)
    // Keep the final move and returned handle together across cancellation. The outer context keeps
    // the caller's dispatcher so it cannot discard the handle on a cancellable dispatch back to UI.
    override suspend fun exportDownload(file: DownloadedFile): DownloadedFile = withContext(NonCancellable) {
        exports.withLock {
            check(!closed) { "更新运行时已关闭" }
            // Linux DEB stays inside the SDK store so requestLinuxDebUpdateInstall can verify ownership.
            if (directLinuxDeb) return@withLock file
            withContext(Dispatchers.IO) {
                val source = Path.of(file.localPath)
                val size = Files.size(source)
                val destination = moveDownloadToDownloads(source, systemDownloadsDirectory(), file.fileName)
                ExportedUpdateFile(destination, size)
            }
        }
    }

    override suspend fun installDownloaded(file: DownloadedFile): UpdateDirectInstallResult = exports.withLock {
        if (closed) return@withLock UpdateDirectInstallResult.Failed("更新运行时已关闭。")
        val activeDownloader = downloader
        if (!directLinuxDeb || activeDownloader == null) {
            return@withLock UpdateDirectInstallResult.Failed("当前安装包类型暂不支持直接安装。")
        }
        val options = LinuxDebInstallOptions(fallbackDownloadsDirectory = systemDownloadsDirectory().toFile())
        mapLinuxDebInstallResult(requestLinuxDebUpdateInstall(activeDownloader, file, options))
    }

    override suspend fun close() {
        checker?.close()
        downloader?.close()
        downloader?.awaitIdle()
        exports.withLock { closed = true }
    }
}

internal fun mapLinuxDebInstallResult(result: LinuxDebInstallResult): UpdateDirectInstallResult = when (result) {
    is LinuxDebInstallResult.Installed ->
        UpdateDirectInstallResult.Installed(result.packageName, result.installedVersion)
    LinuxDebInstallResult.Cancelled -> UpdateDirectInstallResult.Cancelled
    is LinuxDebInstallResult.SavedToDownloads -> UpdateDirectInstallResult.SavedToDownloads(
        savedPath = result.savedPath,
        fileName = result.fileName,
        message = when (result.reason) {
            LinuxDebFallbackReason.UnsupportedPlatform -> "当前系统不支持直接安装 DEB 包，已自动保存到下载目录。"
            LinuxDebFallbackReason.InstallerUnavailable -> "当前系统缺少 DEB 安装工具，已自动保存到下载目录。"
            LinuxDebFallbackReason.ElevationUnavailable -> "当前环境缺少图形提权认证代理，已自动保存到下载目录。"
        },
    )
    is LinuxDebInstallResult.Failed -> UpdateDirectInstallResult.Failed(
        message = when (result.reason) {
            LinuxDebInstallError.UnsupportedFile -> "此文件不是可以安装的 DEB 更新包。"
            LinuxDebInstallError.FileUnavailable -> "下载文件已丢失或发生变化，请重新下载。"
            LinuxDebInstallError.InvalidDeb -> "无法读取此 DEB 更新包，请重新下载。"
            LinuxDebInstallError.ArchitectureMismatch -> "此 DEB 包的系统架构与当前设备不匹配。"
            LinuxDebInstallError.AuthorizationDenied -> "系统提权认证未通过，请重试。"
            LinuxDebInstallError.PackageManagerBusy -> "系统包管理器正被其他程序占用，请稍后重试。"
            LinuxDebInstallError.InstallFailed ->
                if (result.exitCode != null) "系统安装未完成（退出码 ${result.exitCode}），请稍后重试。"
                else "系统安装未完成，请稍后重试。"
            LinuxDebInstallError.FallbackSaveFailed -> "无法将安装包保存到下载目录，请检查目录权限或磁盘空间。"
            LinuxDebInstallError.Busy -> "正在处理此更新包，请稍后重试。"
        },
        fileMissing = result.reason == LinuxDebInstallError.FileUnavailable,
    )
}
