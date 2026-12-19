package com.sinjunyoung.omega.update

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.core.CoreSource
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.download.CoreDownloader
import com.sinjunyoung.omega.core.download.RemoteCore
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.shader.ShaderPack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class UpdateTask {
    Check,
    GameDb,
    Core,
    App,
    ShaderPack,
}

data class TaskProgress(val task: UpdateTask, val name: String?, val progress: Float?)

data class CoreStatus(
    val source: CoreSource,
    val name: String,
    val systems: List<GameSystem>,
    val remote: RemoteCore?,
    val outdated: Boolean,
    val hasBackup: Boolean,
)

data class UpdateReport(
    val checkedAt: Long,
    val app: AppRelease?,
    val appFailed: Boolean,
    val gamedbInstalled: String?,
    val gamedbRemote: String?,
    val cores: List<CoreStatus>,
    val coresFailed: Boolean,
    val shadersInstalled: String?,
    val shadersRemote: String?,
) {
    val gamedbOutdated: Boolean get() = gamedbRemote != null && gamedbRemote != gamedbInstalled

    val shadersOutdated: Boolean get() = shadersInstalled != null && shadersRemote != null && shadersRemote != shadersInstalled
}

data class ReadyApp(val release: AppRelease, val apk: File)

/** What the daily check found for the game DB, cores and shader pack; installed only once the user says yes. */
data class PendingUpdates(val gamedb: String?, val cores: List<CoreStatus>, val shaders: String?) {
    val isEmpty: Boolean get() = gamedb == null && cores.isEmpty() && shaders == null
}

object UpdateCenter {
    private const val TAG = "OmegaUpdate"
    private const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()

    var report by mutableStateOf<UpdateReport?>(null)
        private set

    var running by mutableStateOf<TaskProgress?>(null)
        private set

    var readyApp by mutableStateOf<ReadyApp?>(null)
        private set

    var pending by mutableStateOf<PendingUpdates?>(null)
        private set

    var gamedbRevision by mutableIntStateOf(0)
        private set

    var shaderPackRevision by mutableIntStateOf(0)
        private set

    var failure by mutableStateOf<UpdateTask?>(null)

    val busy: Boolean get() = running != null

    fun autoCheck(context: Context) {
        val app = context.applicationContext
        val settings = UpdateSettings(app)
        val appUpdates = settings.appAuto && AppUpdater(app).enabled
        if (!settings.coresAuto && !settings.gamedbAuto && !settings.shadersAuto && !appUpdates) {
            return
        }
        if (System.currentTimeMillis() - settings.lastCheck < CHECK_INTERVAL_MS) {
            return
        }
        if (settings.wifiOnly && isMetered(app)) {
            return
        }
        scope.launch {
            mutex.withLock {
                val result = check(app)
                if (result.gamedbRemote == null && result.coresFailed && result.appFailed) {
                    return@withLock
                }
                settings.lastCheck = System.currentTimeMillis()
                val updates = PendingUpdates(
                    gamedb = result.gamedbRemote.takeIf { settings.gamedbAuto && result.gamedbOutdated },
                    cores = if (settings.coresAuto) result.cores.filter { it.outdated } else emptyList(),
                    shaders = result.shadersRemote.takeIf { settings.shadersAuto && result.shadersOutdated },
                )
                if (!updates.isEmpty) {
                    pending = updates
                }
                val release = result.app
                if (appUpdates && release != null) {
                    downloadApp(app, release)
                }
            }
        }
    }

    fun applyPending(context: Context, updates: PendingUpdates) {
        val app = context.applicationContext
        pending = null
        scope.launch {
            mutex.withLock {
                updates.gamedb?.let { installGameDb(app, it) }
                updates.cores.forEach { updateCore(app, it) }
                updates.shaders?.let { installShaders(app, it) }
                report = check(app, quiet = true)
            }
        }
    }

    fun dismissPending() {
        pending = null
    }

    fun checkNow(context: Context) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                UpdateSettings(app).lastCheck = System.currentTimeMillis()
                check(app)
            }
        }
    }

    suspend fun ensureGameDb(context: Context) {
        val app = context.applicationContext
        if (!withContext(Dispatchers.IO) { GameDatabase.get(app).isEmpty }) {
            return
        }
        mutex.withLock {
            val remote = runCatching { withContext(Dispatchers.IO) { GameDbUpdater(app).remoteVersion() } }
                .onFailure { Log.w(TAG, "Cannot reach the game DB: ${it.message}") }
                .getOrNull() ?: return@withLock
            installGameDb(app, remote)
        }
    }

    fun updateShaderPack(context: Context) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val remote = report?.shadersRemote ?: return@withLock
                pending = pending?.copy(shaders = null)?.takeUnless { it.isEmpty }
                installShaders(app, remote)
                report = check(app, quiet = true)
            }
        }
    }

    fun updateGameDb(context: Context) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val remote = report?.gamedbRemote ?: return@withLock
                pending = pending?.copy(gamedb = null)?.takeUnless { it.isEmpty }
                installGameDb(app, remote)
                report = check(app, quiet = true)
            }
        }
    }

    fun installShaderPack(context: Context) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val remote = runCatching { withContext(Dispatchers.IO) { ShaderPack(app).remoteVersion() } }
                    .onFailure {
                        Log.w(TAG, "Cannot reach the shader pack: ${it.message}")
                        failure = UpdateTask.ShaderPack
                    }
                    .getOrNull() ?: return@withLock
                installShaders(app, remote)
                report?.let { report = check(app, quiet = true) }
            }
        }
    }

    fun updateCores(context: Context, sources: Set<CoreSource>) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                pending = pending?.let { it.copy(cores = it.cores.filter { core -> core.source !in sources }) }?.takeUnless { it.isEmpty }
                report?.cores?.filter { it.source in sources }?.forEach { updateCore(app, it) }
                report = check(app, quiet = true)
            }
        }
    }

    fun rollbackCore(context: Context, status: CoreStatus) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val restored = runCatching { withContext(Dispatchers.IO) { CoreDownloader(AppPaths(app)).rollback(status.source, status.remote) } }
                    .onFailure { Log.w(TAG, "Core rollback failed for ${status.name}: ${it.message}") }
                    .getOrDefault(false)
                if (!restored) {
                    failure = UpdateTask.Core
                }
                report = check(app, quiet = true)
            }
        }
    }

    fun updateApp(context: Context, onReady: (ReadyApp) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            val ready = mutex.withLock {
                val release = report?.app ?: return@withLock null
                downloadApp(app, release, announce = false)
            } ?: return@launch
            onReady(ready)
        }
    }

    fun install(context: Context, ready: ReadyApp) {
        val app = context.applicationContext
        scope.launch {
            runCatching { AppUpdater(app).install(ready.apk) }
                .onFailure {
                    Log.w(TAG, "Cannot install ${ready.apk.name}: ${it.message}")
                    failure = UpdateTask.App
                }
        }
    }

    fun dismissReadyApp() {
        readyApp = null
    }

    private suspend fun check(context: Context, quiet: Boolean = false): UpdateReport {
        if (!quiet) {
            running = TaskProgress(UpdateTask.Check, null, null)
        }
        try {
            val result = withContext(Dispatchers.IO) {
                val gamedb = GameDbUpdater(context)
                val gamedbRemote = runCatching { gamedb.remoteVersion() }
                    .onFailure { Log.w(TAG, "Game DB check failed: ${it.message}") }
                    .getOrNull()
                val updater = AppUpdater(context)
                var appFailed = false
                val release = if (updater.enabled) {
                    runCatching { updater.latest() }
                        .onFailure {
                            appFailed = true
                            Log.w(TAG, "App check failed: ${it.message}")
                        }
                        .getOrNull()
                        ?.takeIf(updater::isNewer)
                } else {
                    null
                }
                val shaders = ShaderPack(context)
                val shadersInstalled = shaders.installedVersion
                val shadersRemote = if (shadersInstalled != null) {
                    runCatching { shaders.remoteVersion() }.onFailure { Log.w(TAG, "Shader pack check failed: ${it.message}") }.getOrNull()
                } else {
                    null
                }
                val downloader = CoreDownloader(AppPaths(context))
                val groups = CoreRegistry.all.groupBy { it.source }.filterKeys(downloader::isInstalled)
                val remotes = downloader.remoteVersions(groups.keys)
                val cores = groups.map { (source, descriptors) ->
                    val remote = remotes[source]
                    CoreStatus(
                        source = source,
                        name = descriptors.first().displayName,
                        systems = descriptors.map { it.system }.distinct(),
                        remote = remote,
                        outdated = remote != null && downloader.isOutdated(source, remote),
                        hasBackup = downloader.hasBackup(source),
                    )
                }.sortedBy { it.name.lowercase() }
                UpdateReport(
                    checkedAt = System.currentTimeMillis(),
                    app = release,
                    appFailed = updater.enabled && appFailed,
                    gamedbInstalled = gamedb.installedVersion,
                    gamedbRemote = gamedbRemote,
                    cores = cores,
                    coresFailed = groups.isNotEmpty() && remotes.isEmpty(),
                    shadersInstalled = shadersInstalled,
                    shadersRemote = shadersRemote,
                )
            }
            report = result
            return result
        } finally {
            if (!quiet) {
                running = null
            }
        }
    }

    private suspend fun installGameDb(context: Context, version: String) {
        running = TaskProgress(UpdateTask.GameDb, null, 0f)
        try {
            GameDbUpdater(context).install(version, reporter(UpdateTask.GameDb, null))
            gamedbRevision++
            Log.i(TAG, "Game DB $version installed")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Game DB update failed: ${e.message}")
            failure = UpdateTask.GameDb
        } finally {
            running = null
        }
    }

    private suspend fun installShaders(context: Context, version: String) {
        running = TaskProgress(UpdateTask.ShaderPack, null, 0f)
        try {
            ShaderPack(context).install(version, reporter(UpdateTask.ShaderPack, null))
            shaderPackRevision++
            Log.i(TAG, "Shader pack $version installed")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Shader pack update failed: ${e.message}")
            failure = UpdateTask.ShaderPack
        } finally {
            running = null
        }
    }

    private suspend fun updateCore(context: Context, status: CoreStatus) {
        running = TaskProgress(UpdateTask.Core, status.name, 0f)
        try {
            CoreDownloader(AppPaths(context)).update(status.source, status.remote, reporter(UpdateTask.Core, status.name))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Core update failed for ${status.name}: ${e.message}")
            failure = UpdateTask.Core
        } finally {
            running = null
        }
    }

    private suspend fun downloadApp(context: Context, release: AppRelease, announce: Boolean = true): ReadyApp? {
        running = TaskProgress(UpdateTask.App, release.version, 0f)
        return try {
            val apk = AppUpdater(context).download(release, reporter(UpdateTask.App, release.version))
            ReadyApp(release, apk).also { if (announce) readyApp = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "App download failed: ${e.message}")
            failure = UpdateTask.App
            null
        } finally {
            running = null
        }
    }

    private fun reporter(task: UpdateTask, name: String?): (Float) -> Unit {
        var last = -1f
        return { progress ->
            if (progress - last >= 0.01f || progress >= 1f) {
                last = progress
                scope.launch {
                    if (running?.task == task) {
                        running = TaskProgress(task, name, progress)
                    }
                }
            }
        }
    }

    private fun isMetered(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return manager.isActiveNetworkMetered
    }
}
