package tk.glucodata.update

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tk.glucodata.BuildConfig
import java.io.File

/** Where the download/install sequence currently stands. */
enum class UpdateStage {
    IDLE,
    DOWNLOADING,
    VERIFYING,
    READY_TO_INSTALL,
    INSTALLING
}

data class AppUpdateUiState(
    /** False on debug builds and store installs; the UI then explains instead of offering. */
    val supported: Boolean = true,
    val blocker: UpdateEligibility.Blocker? = null,
    /** The one-time opt-in card has not been answered yet. */
    val introPending: Boolean = false,
    val autoCheckEnabled: Boolean = false,
    /** The https URL releases are read from. */
    val updateSource: String = "",
    val isDefaultUpdateSource: Boolean = true,
    val checking: Boolean = false,
    val lastCheckAtMillis: Long = 0L,
    val error: UpdateError? = null,
    val available: AvailableUpdate? = null,
    val stage: UpdateStage = UpdateStage.IDLE,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val readyFilePath: String? = null,
    val bannerDismissed: Boolean = true
) {
    val installedVersionName: String get() = BuildConfig.BASE_VERSION_NAME
    val installedVersionCode: Int get() = BuildConfig.VERSION_CODE

    /** The dashboard shows at most one of these, and only when there is something to say. */
    val showIntroCard: Boolean get() = supported && introPending
    val showUpdateCard: Boolean
        get() = supported && !introPending && available != null && !bannerDismissed

    val downloadFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/**
 * Single owner of updater state, shared by the dashboard card and the App updates screen.
 *
 * An object rather than a ViewModel because the same state has to be reachable from a
 * [android.content.BroadcastReceiver] (install result) and from a WorkManager worker
 * (background check), neither of which has a ViewModelStore.
 */
object AppUpdateController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(AppUpdateUiState())
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    private var downloadGeneration = 0L

    /**
     * Called once per app start. Reloads persisted state, drops a staged APK left over from a
     * completed install, and (re)schedules the daily check when it is enabled.
     */
    fun initialize(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val blocker = UpdateEligibility.blocker(appContext)
            if (blocker != null) {
                AppUpdateCheckWorker.cancel(appContext)
                UpdateDownloader.clearStaged(appContext)
                _state.update { it.copy(supported = false, blocker = blocker, introPending = false) }
                return@launch
            }

            // A cached release that is no longer newer than the running build means the update
            // was installed (or a downgrade happened); either way the staged file is dead weight.
            val cached = AppUpdateSettings.cachedUpdate(appContext)
            if (cached != null && !isStillNewer(cached)) {
                AppUpdateSettings.clearCachedUpdate(appContext)
                UpdateDownloader.clearStaged(appContext)
            }

            refreshFromSettings(appContext)
            if (AppUpdateSettings.isAutoCheckEnabled(appContext)) {
                AppUpdateCheckWorker.schedule(appContext)
            }
        }
    }

    /** Re-reads persisted state. Safe to call from a worker thread. */
    @Synchronized
    fun refreshFromSettings(context: Context) {
        val appContext = context.applicationContext
        val blocker = UpdateEligibility.blocker(appContext)
        val cached = AppUpdateSettings.cachedUpdate(appContext)?.takeIf { isStillNewer(it) }
        val previous = _state.value.available
        if (previous != null && (cached == null || previous.identity != cached.identity ||
                previous.versionCode != cached.versionCode || previous.artifact != cached.artifact)) {
            cancelDownload(appContext)
        }
        val dismissed = AppUpdateSettings.dismissedIdentity(appContext)
        _state.update { current ->
            current.copy(
                supported = blocker == null,
                blocker = blocker,
                introPending = blocker == null && !AppUpdateSettings.isIntroAnswered(appContext),
                autoCheckEnabled = AppUpdateSettings.isAutoCheckEnabled(appContext),
                updateSource = AppUpdateSettings.updateSource(appContext),
                isDefaultUpdateSource = AppUpdateSettings.isDefaultUpdateSource(appContext),
                lastCheckAtMillis = AppUpdateSettings.lastCheckAtMillis(appContext),
                // A live error (download failed, signature mismatch) outranks the persisted
                // check error — otherwise re-entering a screen quietly wipes what the user is
                // reading. Only fall back to the stored one when nothing is in flight.
                error = current.error
                    ?: AppUpdateSettings.lastError(appContext).takeIf { current.stage == UpdateStage.IDLE },
                available = cached,
                bannerDismissed = cached == null || dismissed == cached.identity,

            )
        }
    }

    /** Answers the one-time opt-in card. */
    fun answerIntro(context: Context, enable: Boolean) {
        val appContext = context.applicationContext
        AppUpdateSettings.setAutoCheckEnabled(appContext, enable)
        refreshFromSettings(appContext)
        if (enable) {
            AppUpdateCheckWorker.schedule(appContext)
            checkNow(appContext)
        } else {
            AppUpdateCheckWorker.cancel(appContext)
        }
    }

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) = answerIntro(context, enabled)

    /** Points the updater at a different https source. Pass null to restore the default. */
    @Synchronized
    fun setUpdateSource(context: Context, url: String?) {
        val appContext = context.applicationContext
        AppUpdateSettings.setUpdateSource(appContext, url)
        // Whatever the previous source found no longer applies.
        AppUpdateSettings.clearCachedUpdate(appContext)
        AppUpdateSettings.setDismissedIdentity(appContext, null)
        cancelDownload(appContext)
        refreshFromSettings(appContext)
        if (AppUpdateSettings.isAutoCheckEnabled(appContext)) checkNow(appContext)
    }

    @Synchronized
    fun checkNow(context: Context, onResult: ((UpdateCheckResult) -> Unit)? = null) {
        val appContext = context.applicationContext
        if (_state.value.checking || !UpdateEligibility.isSupported(appContext)) return
        if (_state.value.stage in setOf(UpdateStage.DOWNLOADING, UpdateStage.VERIFYING, UpdateStage.INSTALLING)) return
        _state.update { it.copy(checking = true, error = null) }
        scope.launch {
            val result = UpdateSourceClient.check(AppUpdateSettings.updateSource(appContext))
            AppUpdateSettings.recordCheck(appContext, result, System.currentTimeMillis())
            // The dismissal is keyed by release identity, so finding the same release again
            // keeps the card hidden while a genuinely new one still gets to show up once.
            // Clearing it here would turn every daily check into a re-nag.
            _state.update { it.copy(checking = false, error = null) }
            refreshFromSettings(appContext)
            (result as? UpdateCheckResult.Failed)?.let { failure ->
                _state.update { it.copy(error = failure.error) }
            }
            onResult?.invoke(result)
        }
    }

    @Synchronized
    fun startDownload(context: Context, autoInstall: Boolean = false) {
        val appContext = context.applicationContext
        val update = _state.value.available ?: return
        if (_state.value.stage != UpdateStage.IDLE) return
        val owner = ++downloadGeneration
        UpdateDownloader.clearStaged(appContext)

        _state.update {
            it.copy(
                stage = UpdateStage.DOWNLOADING,
                downloadedBytes = 0L,
                totalBytes = update.artifact.sizeBytes,
                error = null,
                readyFilePath = null
            )
        }
        downloadJob?.cancel()
        downloadJob = scope.launch {
            when (val outcome = UpdateDownloader.download(appContext, update) { read, total ->
                synchronized(this@AppUpdateController) {
                    if (owner == downloadGeneration) _state.update { it.copy(downloadedBytes = read, totalBytes = total) }
                }
            }) {
                is UpdateDownloader.Outcome.Failed -> synchronized(this@AppUpdateController) {
                    if (owner == downloadGeneration) failDownload(outcome.error)
                }
                is UpdateDownloader.Outcome.Ok -> {
                    synchronized(this@AppUpdateController) {
                        if (owner != downloadGeneration) {
                            outcome.file.delete()
                            return@launch
                        }
                        _state.update { it.copy(stage = UpdateStage.VERIFYING) }
                    }
                    val problem = ApkVerifier.verify(appContext, outcome.file, update)
                    synchronized(this@AppUpdateController) {
                        if (owner != downloadGeneration) {
                            outcome.file.delete()
                        } else if (problem != null) {
                            outcome.file.delete()
                            failDownload(problem)
                        } else {
                            _state.update {
                                it.copy(stage = UpdateStage.READY_TO_INSTALL, readyFilePath = outcome.file.absolutePath, error = null)
                            }
                            if (autoInstall) install(appContext)
                        }
                    }
                }
            }
        }
    }

    @Synchronized
    fun cancelDownload(context: Context) {
        ++downloadGeneration
        downloadJob?.cancel()
        downloadJob = null
        UpdateDownloader.clearStaged(context.applicationContext)
        _state.update {
            it.copy(stage = UpdateStage.IDLE, downloadedBytes = 0L, readyFilePath = null, error = null)
        }
    }

    /**
     * Commits the staged APK. Control passes to the system installer, which shows its own
     * confirmation; results come back through [AppUpdateInstallReceiver].
     */
    @Synchronized
    fun install(context: Context) {
        val appContext = context.applicationContext
        if (_state.value.stage != UpdateStage.READY_TO_INSTALL) return
        val owner = downloadGeneration
        val path = _state.value.readyFilePath ?: return
        val file = File(path)
        if (!file.isFile) {
            _state.update { it.copy(stage = UpdateStage.IDLE, readyFilePath = null, error = UpdateError.STORAGE) }
            return
        }
        _state.update { it.copy(stage = UpdateStage.INSTALLING, error = null) }
        scope.launch {
            val problem = AppUpdateInstaller.install(appContext, file)
            if (problem != null) synchronized(this@AppUpdateController) {
                if (owner == downloadGeneration) _state.update { it.copy(stage = UpdateStage.READY_TO_INSTALL, error = problem) }
            }
        }
    }

    /** Called from the install status receiver. */
    @Synchronized
    fun onInstallFailed(context: Context, error: UpdateError) {
        // Keep the staged APK when it survived, so "Install" can simply be tapped again.
        if (_state.value.stage != UpdateStage.INSTALLING) return
        val ready = _state.value.readyFilePath?.let { File(it).isFile } == true
        _state.update {
            it.copy(
                stage = if (ready) UpdateStage.READY_TO_INSTALL else UpdateStage.IDLE,
                error = error
            )
        }
        if (!ready) UpdateDownloader.clearStaged(context.applicationContext)
    }

    /** Hides the dashboard card for this release only. */
    fun dismissBanner(context: Context) {
        val appContext = context.applicationContext
        val identity = _state.value.available?.identity ?: return
        AppUpdateSettings.setDismissedIdentity(appContext, identity)
        _state.update { it.copy(bannerDismissed = true) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun failDownload(error: UpdateError) {
        _state.update {
            it.copy(stage = UpdateStage.IDLE, readyFilePath = null, downloadedBytes = 0L, error = error)
        }
    }

    private fun isStillNewer(update: AvailableUpdate): Boolean =
        GithubReleaseParser.isNewerThanInstalled(
            update = update,
            installedVersionCode = BuildConfig.VERSION_CODE,
            installedVersionName = BuildConfig.BASE_VERSION_NAME
        )
}
