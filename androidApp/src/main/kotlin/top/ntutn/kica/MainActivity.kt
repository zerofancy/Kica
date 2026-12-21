package top.ntutn.kica

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import top.ntutn.kica.update.UpdateHostActions
import top.ntutn.kica.update.UpdateInstallResult
import top.ntutn.kica.update.UpdateInstallSessionState
import top.ntutn.kica.update.UpdateInstallSessionStatus
import top.ntutn.updater.AndroidInstallResult
import top.ntutn.updater.AndroidInstallSessionState
import top.ntutn.updater.AndroidInstallSessionStatus
import top.ntutn.updater.AndroidInstallSettingsResult
import top.ntutn.updater.acknowledgeAndroidUpdateInstallStatus
import top.ntutn.updater.cancelAndroidUpdateInstall
import top.ntutn.updater.continueAndroidUpdateInstall
import top.ntutn.updater.observeAndroidUpdateInstallStatus
import top.ntutn.updater.requestAndroidUpdateInstall
import top.ntutn.updater.openAndroidInstallPermissionSettings
import top.ntutn.kica.model.AppSettings
import top.ntutn.kica.ui.KicaApp
import com.arkivanov.decompose.defaultComponentContext
import top.ntutn.kica.ui.navigation.AppServices
import top.ntutn.kica.ui.navigation.RootComponent

class MainActivity : ComponentActivity() {
    private var foreground by mutableStateOf(false)
    private var installationJob: Job? = null

    override fun onResume() {
        super.onResume()
        foreground = true
    }

    override fun onPause() {
        foreground = false
        installationJob?.cancel()
        super.onPause()
    }
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val legacyStoragePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            (application as KicaApplication).container.legacyStoragePermission.deliver(granted)
        }
    private val documentTree =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let {
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        it,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
            (application as KicaApplication).container.documentTreePicker.deliver(uri?.toString())
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val container = (application as KicaApplication).container
        container.documentTreePicker.bind { documentTree.launch(null) }
        container.legacyStoragePermission.bind {
            legacyStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val root = RootComponent(
            defaultComponentContext(),
            AppServices(container.pica, container.library, container.downloads, container.platform, container.titleTranslation, updates = container.updates),
        )
        lifecycleScope.launch {
            root.updateInstallationAllowed.collect { allowed ->
                if (!allowed) installationJob?.cancel()
            }
        }
        setContent {
            val settings by container.library.settings().collectAsState(initial = AppSettings())
            var rawInstallSession by remember { mutableStateOf<AndroidInstallSessionStatus?>(null) }
            LaunchedEffect(foreground) {
                if (foreground) {
                    observeAndroidUpdateInstallStatus(this@MainActivity).collect { rawInstallSession = it }
                }
            }
            LaunchedEffect(settings.preventScreenshots) {
                if (settings.preventScreenshots) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            val canDispatchInstall = {
                foreground && root.canInstallUpdate() && !isFinishing && !isDestroyed && container.updates.info.enabled
            }
            suspend fun runForegroundInstall(action: suspend () -> AndroidInstallResult): UpdateInstallResult {
                if (!canDispatchInstall()) return UpdateInstallResult.Failed
                val job = currentCoroutineContext()[Job]
                installationJob = job
                return try {
                    when (action()) {
                        AndroidInstallResult.Dispatched -> UpdateInstallResult.Dispatched
                        AndroidInstallResult.PermissionRequired -> UpdateInstallResult.PermissionRequired
                        is AndroidInstallResult.Failed -> UpdateInstallResult.Failed
                    }
                } finally {
                    if (installationJob === job) installationJob = null
                }
            }
            KicaApp(
                root,
                foreground = foreground,
                updateActions = UpdateHostActions(
                    install = { file -> runForegroundInstall { requestAndroidUpdateInstall(this@MainActivity, file) } },
                    openInstallSettings = {
                        canDispatchInstall() &&
                            openAndroidInstallPermissionSettings(this@MainActivity) == AndroidInstallSettingsResult.Opened
                    },
                    installSession = rawInstallSession?.toUpdateInstallSessionStatus(),
                    continueInstall = { runForegroundInstall { continueAndroidUpdateInstall(this@MainActivity) } },
                    cancelInstall = { sessionId ->
                        if (!canDispatchInstall()) UpdateInstallResult.Failed
                        else when (cancelAndroidUpdateInstall(applicationContext, sessionId)) {
                            AndroidInstallResult.Dispatched -> UpdateInstallResult.Dispatched
                            AndroidInstallResult.PermissionRequired -> UpdateInstallResult.PermissionRequired
                            is AndroidInstallResult.Failed -> UpdateInstallResult.Failed
                        }
                    },
                    acknowledgeInstall = { status ->
                        val raw = rawInstallSession?.takeIf {
                            it.sessionId == status.sessionId &&
                                it.versionCode == status.versionCode &&
                                it.toUpdateInstallSessionStatus().state == status.state
                        } ?: return@UpdateHostActions true
                        try {
                            acknowledgeAndroidUpdateInstallStatus(applicationContext, raw)
                            true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        }
                    },
                ),
            )
        }
    }

    override fun onDestroy() {
        (application as KicaApplication).container.documentTreePicker.unbind()
        (application as KicaApplication).container.legacyStoragePermission.unbind()
        super.onDestroy()
    }
}

private fun AndroidInstallSessionStatus.toUpdateInstallSessionStatus(): UpdateInstallSessionStatus =
    UpdateInstallSessionStatus(
        sessionId = sessionId,
        versionCode = versionCode,
        state = when (state) {
            AndroidInstallSessionState.Installing -> UpdateInstallSessionState.Installing
            AndroidInstallSessionState.UserActionRequired -> UpdateInstallSessionState.UserActionRequired
            AndroidInstallSessionState.Confirming -> UpdateInstallSessionState.Confirming
            AndroidInstallSessionState.Succeeded -> UpdateInstallSessionState.Succeeded
            AndroidInstallSessionState.Failed -> UpdateInstallSessionState.Failed
        },
        acknowledged = acknowledged,
    )
