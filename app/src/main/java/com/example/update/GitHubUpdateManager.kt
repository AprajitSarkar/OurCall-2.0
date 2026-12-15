package com.example.update

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.data.PulseCallRepository
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.p2p.LocalNetworkSignaling
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class GitHubReleaseInfo(
    val releaseKey: String,
    val repoSlug: String,
    val title: String,
    val tagName: String,
    val versionName: String,
    val versionCode: Int,
    val buildNumber: Int,
    val releaseNotes: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val publishedAtIso: String,
    val publishedAtMillis: Long
)

enum class ApkInstallResult {
    LAUNCHED_INSTALLER,
    NEEDS_UNKNOWN_SOURCES_PERMISSION,
    OPENED_DOWNLOADS_FALLBACK,
    FAILED
}

data class UpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: GitHubReleaseInfo? = null,
    val shouldPromptScreen: Boolean = false,
    val lastCheckedMillis: Long = 0L,
    val statusMessage: String = "",
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadSpeedBytesPerSec: Long = 0L,
    val downloadedFileName: String? = null,
    val downloadedApkFilePath: String? = null,
    val downloadedApkUri: String? = null,
    val downloadCompleted: Boolean = false,
    val downloadError: String? = null
)

/**
 * Play-Policy compliant GitHub Releases update detector & in-app downloader for OurCall.
 *
 * - Queries ONLY the public GitHub Releases HTTPS API (`api.github.com/repos/{owner}/{repo}/releases/latest`).
 * - Downloads the verified GitHub Release file inside the app with a real-time progress bar straight into
 *   the device's Downloads folder (zero storage permissions via MediaStore.Downloads on Android 10+).
 * - Never requests `REQUEST_INSTALL_PACKAGES` and never executes external code dynamically.
 */
class GitHubUpdateManager(
    private val context: Context,
    private val repository: PulseCallRepository,
    private val localSignaling: LocalNetworkSignaling? = null
) {
    companion object {
        const val EXTRA_OPEN_UPDATE = "ourcall_open_update_screen"
        private const val CHANNEL_UPDATES = "ourcall_app_updates"
        private const val NOTIFICATION_ID_UPDATE = 4901
        private const val BACKGROUND_POLL_INTERVAL_MS = 5L * 60L * 1000L // 5 minutes
        private const val RESUME_CHECK_MIN_GAP_MS = 60_000L // 60 seconds
        private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
        private val BUILD_NUMBER_REGEX = Regex("build:(\\d+)", RegexOption.IGNORE_CASE)
        private val VERSION_CODE_REGEX = Regex("versionCode:(\\d+)", RegexOption.IGNORE_CASE)
        private val SEMVER_REGEX = Regex("v?(\\d+)\\.(\\d+)\\.(\\d+)(?:\\.(\\d+))?")

        fun normalizeRepoSlug(raw: String): String {
            val trimmed = raw.trim()
                .removePrefix("https://api.github.com/repos/")
                .removePrefix("http://api.github.com/repos/")
                .removePrefix("https://www.github.com/")
                .removePrefix("http://www.github.com/")
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("www.github.com/")
                .removePrefix("github.com/")
                .substringBefore("?")
                .substringBefore("#")
                .removeSuffix(".git")
                .trim('/')
            val parts = trimmed.split("/").filter { it.isNotBlank() }
            return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else trimmed
        }

        fun toGitHubRepoUrl(raw: String): String {
            val slug = normalizeRepoSlug(raw)
            return if (REPO_SLUG_REGEX.matches(slug)) "https://github.com/$slug" else ""
        }

        fun isValidRepoSlug(raw: String): Boolean {
            return REPO_SLUG_REGEX.matches(normalizeRepoSlug(raw))
        }

        fun isVerifiedGitHubUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val lower = url.trim().lowercase(Locale.US)
            return lower.startsWith("https://github.com/") ||
                lower.startsWith("https://objects.githubusercontent.com/") ||
                lower.startsWith("https://release-assets.githubusercontent.com/")
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var remoteSourceObserverJob: Job? = null
    private var adminSeedJob: Job? = null
    private var downloadJob: Job? = null
    private var lastNotifiedReleaseKey: String? = null

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    fun startBackgroundMonitoring() {
        if (monitorJob?.isActive == true) return
        ensureNotificationChannel()

        // Observe live Firebase RTDB /update_source changes so all devices switch immediately when Admin edits it
        if (remoteSourceObserverJob?.isActive != true && localSignaling != null) {
            remoteSourceObserverJob = scope.launch {
                var lastAppliedSlug = ""
                localSignaling.remoteUpdateSource.collect { remote ->
                    val slug = remote?.repoSlug?.let(::normalizeRepoSlug).orEmpty()
                    if (isValidRepoSlug(slug) && !slug.equals(lastAppliedSlug, ignoreCase = true)) {
                        lastAppliedSlug = slug
                        val currentSettings = repository.settingsFlow.first()
                        if (!currentSettings.githubRepoSlug.equals(slug, ignoreCase = true)) {
                            repository.setGithubRepoSlug(slug)
                        }
                        if (currentSettings.autoCheckUpdates) {
                            checkForUpdatesInternal(manual = false)
                        }
                    }
                }
            }
        }

        // If an Admin connects and Firebase RTDB /update_source does not exist yet, auto-seed it with the active repo
        if (adminSeedJob?.isActive != true && localSignaling != null) {
            adminSeedJob = scope.launch {
                localSignaling.isAdmin.collect { admin ->
                    if (admin && localSignaling.remoteUpdateSource.value == null) {
                        val settings = repository.settingsFlow.first()
                        val seedSlug = normalizeRepoSlug(
                            settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
                        )
                        if (isValidRepoSlug(seedSlug)) {
                            localSignaling.seedUpdateSourceIfMissing(seedSlug)
                        }
                    }
                }
            }
        }

        monitorJob = scope.launch {
            // Automatically remove any downloaded OurCall APK files for versions already installed
            cleanupAlreadyInstalledUpdateApks()
            // Brief startup delay so UI settles smoothly on launch
            delay(2500L)
            while (isActive) {
                val settings = repository.settingsFlow.first()
                val effectiveSlug = resolveEffectiveRepoSlug(settings.githubRepoSlug, fetchRemoteLive = true)
                if (settings.autoCheckUpdates && isValidRepoSlug(effectiveSlug)) {
                    checkForUpdatesInternal(manual = false)
                }
                delay(BACKGROUND_POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun resolveEffectiveRepoSlug(
        localSettingsSlug: String,
        fetchRemoteLive: Boolean
    ): String {
        val remoteSource = if (fetchRemoteLive) {
            localSignaling?.fetchRemoteUpdateSourceOnce() ?: localSignaling?.remoteUpdateSource?.value
        } else {
            localSignaling?.remoteUpdateSource?.value
        }
        val rtdbSlug = remoteSource?.repoSlug?.let(::normalizeRepoSlug).orEmpty()
        if (isValidRepoSlug(rtdbSlug)) {
            if (!localSettingsSlug.equals(rtdbSlug, ignoreCase = true)) {
                runCatching { repository.setGithubRepoSlug(rtdbSlug) }
            }
            return rtdbSlug
        }
        return normalizeRepoSlug(localSettingsSlug.ifBlank { BuildConfig.GITHUB_REPO })
    }

    /**
     * Automatically deletes previously downloaded `OurCall-v*.apk` update packages owned by this app
     * once the user has installed and opened that version (or a newer version).
     * Requires zero storage permissions (scoped MediaStore ownership on Android 10+).
     */
    private fun cleanupAlreadyInstalledUpdateApks() {
        val installedTuple = parseVersionTuple(BuildConfig.VERSION_NAME) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val projection = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME
                )
                val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
                val selectionArgs = arrayOf("OurCall-v%.apk")
                resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idIdx)
                        val name = cursor.getString(nameIdx) ?: continue
                        val fileTuple = parseVersionTuple(name) ?: continue
                        if (compareVersionTuples(fileTuple, installedTuple) <= 0) {
                            val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                            runCatching { resolver.delete(uri, null, null) }
                        }
                    }
                }
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.startsWith("OurCall-v") && file.name.endsWith(".apk")) {
                        val fileTuple = parseVersionTuple(file.name)
                        if (fileTuple != null && compareVersionTuples(fileTuple, installedTuple) <= 0) {
                            runCatching { file.delete() }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("Updates", "Post-update APK cleanup skipped", e)
        }
    }

    /**
     * Triggered from MainActivity.onResume() so newly published GitHub releases are detected
     * promptly when the user opens or returns to OurCall (throttled to once per 60 seconds).
     */
    fun checkIfStale() {
        val current = _state.value
        if (current.isChecking) return
        if (System.currentTimeMillis() - current.lastCheckedMillis < RESUME_CHECK_MIN_GAP_MS) return
        scope.launch {
            val settings = repository.settingsFlow.first()
            val effectiveSlug = resolveEffectiveRepoSlug(settings.githubRepoSlug, fetchRemoteLive = true)
            if (settings.autoCheckUpdates && isValidRepoSlug(effectiveSlug)) {
                checkForUpdatesInternal(manual = false)
            }
        }
    }

    fun checkNow(onResult: ((String) -> Unit)? = null) {
        scope.launch {
            val message = checkForUpdatesInternal(manual = true)
            if (onResult != null) {
                withContext(Dispatchers.Main.immediate) { onResult(message) }
            }
        }
    }

    fun openUpdateScreen() {
        if (_state.value.availableUpdate != null) {
            _state.update { it.copy(shouldPromptScreen = true) }
        }
    }

    fun dismissPromptForNow() {
        _state.update { it.copy(shouldPromptScreen = false) }
    }

    fun skipCurrentUpdate() {
        val current = _state.value.availableUpdate ?: return
        scope.launch {
            repository.setSkippedUpdateId(current.releaseKey)
            _state.update {
                it.copy(
                    shouldPromptScreen = false,
                    statusMessage = "Skipped ${current.title}"
                )
            }
        }
    }

    /**
     * Streams the verified GitHub release file inside OurCall with live progress tracking,
     * saving it directly into the device's Downloads folder without leaving the app.
     */
    fun startInAppDownload(release: GitHubReleaseInfo) {
        val downloadUrl = release.apkDownloadUrl?.takeIf { isVerifiedGitHubUrl(it) }
        if (downloadUrl.isNullOrBlank()) {
            _state.update {
                it.copy(
                    isDownloading = false,
                    downloadCompleted = false,
                    downloadError = "This release does not attach a direct download file yet. Use View on GitHub below."
                )
            }
            return
        }
        if (_state.value.isDownloading) return

        val safeVersion = release.versionName.removePrefix("v").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val fileName = "OurCall-v$safeVersion.apk"

        downloadJob?.cancel()
        downloadJob = scope.launch {
            _state.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes.coerceAtLeast(0L),
                    downloadSpeedBytesPerSec = 0L,
                    downloadedFileName = fileName,
                    downloadedApkFilePath = null,
                    downloadedApkUri = null,
                    downloadCompleted = false,
                    downloadError = null,
                    statusMessage = "Downloading $fileName…"
                )
            }

            var mediaStoreUri: Uri? = null
            var installableFile: File? = null
            try {
                val conn = openConnectionWithVerifiedRedirects(downloadUrl)
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    throw IllegalStateException("GitHub returned HTTP $code")
                }
                val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes.coerceAtLeast(0L)
                _state.update { it.copy(totalBytes = contentLength) }

                // Always write an app-owned APK in external Download/ so FileProvider can hand it
                // directly to Android's PackageInstaller across every OEM and Android version.
                val appUpdatesDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir
                appUpdatesDir.mkdirs()
                val localApk = File(appUpdatesDir, fileName)
                if (localApk.exists()) localApk.delete()
                installableFile = localApk

                val publicDownloadsStream: OutputStream? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                            put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OurCall")
                            put(MediaStore.Downloads.IS_PENDING, 1)
                        }
                        val resolver = context.contentResolver
                        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        mediaStoreUri = uri
                        uri?.let { resolver.openOutputStream(it) }
                    }.getOrNull()
                } else {
                    null
                }

                conn.inputStream.use { input ->
                    FileOutputStream(localApk).use { localOut ->
                        try {
                            val buffer = ByteArray(32 * 1024)
                            var copied = 0L
                            var lastTickAt = System.currentTimeMillis()
                            var bytesSinceTick = 0L
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                localOut.write(buffer, 0, read)
                                publicDownloadsStream?.let { pubOut ->
                                    runCatching { pubOut.write(buffer, 0, read) }
                                }
                                copied += read
                                bytesSinceTick += read
                                val now = System.currentTimeMillis()
                                val elapsed = now - lastTickAt
                                if (elapsed >= 180L) {
                                    val speed = if (elapsed > 0L) (bytesSinceTick * 1000L) / elapsed else 0L
                                    val progress = if (contentLength > 0L) {
                                        (copied.toFloat() / contentLength.toFloat()).coerceIn(0f, 0.995f)
                                    } else {
                                        0f
                                    }
                                    _state.update {
                                        it.copy(
                                            downloadedBytes = copied,
                                            totalBytes = contentLength,
                                            downloadProgress = progress,
                                            downloadSpeedBytesPerSec = speed
                                        )
                                    }
                                    lastTickAt = now
                                    bytesSinceTick = 0L
                                }
                            }
                            localOut.flush()
                            publicDownloadsStream?.let { runCatching { it.flush() } }
                        } finally {
                            publicDownloadsStream?.let { runCatching { it.close() } }
                        }
                    }
                }
                conn.disconnect()

                if (!isActive) throw CancellationException("Download cancelled")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaStoreUri != null) {
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    runCatching {
                        context.contentResolver.update(mediaStoreUri!!, doneValues, null, null)
                    }
                }

                _state.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        downloadedBytes = it.totalBytes.takeIf { tb -> tb > 0L } ?: it.downloadedBytes,
                        downloadSpeedBytesPerSec = 0L,
                        downloadedFileName = fileName,
                        downloadedApkFilePath = localApk.absolutePath,
                        downloadedApkUri = mediaStoreUri?.toString(),
                        downloadCompleted = true,
                        downloadError = null,
                        statusMessage = "$fileName is ready to install"
                    )
                }
            } catch (ce: CancellationException) {
                cleanupIncompleteDownload(mediaStoreUri, installableFile)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 0f,
                        downloadedBytes = 0L,
                        downloadSpeedBytesPerSec = 0L,
                        downloadedApkFilePath = null,
                        downloadedApkUri = null,
                        downloadCompleted = false,
                        downloadError = null,
                        statusMessage = "Download cancelled"
                    )
                }
            } catch (e: Exception) {
                cleanupIncompleteDownload(mediaStoreUri, installableFile)
                AppDiagnosticsLogger.logError("Updates", "In-app download failed", e)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        downloadSpeedBytesPerSec = 0L,
                        downloadedApkFilePath = null,
                        downloadedApkUri = null,
                        downloadCompleted = false,
                        downloadError = e.message ?: "Download failed. Please check your connection and try again.",
                        statusMessage = "Download failed"
                    )
                }
            }
        }
    }

    fun cancelInAppDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    private fun cleanupIncompleteDownload(mediaStoreUri: Uri?, legacyFile: File?) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaStoreUri != null) {
                context.contentResolver.delete(mediaStoreUri, null, null)
            }
            legacyFile?.delete()
        } catch (_: Exception) {}
    }

    private fun openConnectionWithVerifiedRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(6) {
            if (!isVerifiedGitHubUrl(currentUrl)) {
                throw SecurityException("Blocked unverified redirect host")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "OurCall-Android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("Empty redirect location")
                currentUrl = location
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    /**
     * Launches Android's Package Installer directly for the downloaded OurCall APK.
     * On Android 8+ (API 26+), if "Install unknown apps" is not yet allowed for OurCall,
     * opens the system permission toggle directly so the user can allow it and tap Install.
     */
    fun installDownloadedUpdate(activityContext: Context): ApkInstallResult {
        val current = _state.value
        val apkUri: Uri? = run {
            val localFile = current.downloadedApkFilePath?.let { File(it) }
            if (localFile != null && localFile.exists() && localFile.length() > 0L) {
                runCatching {
                    FileProvider.getUriForFile(
                        activityContext,
                        "${activityContext.packageName}.fileprovider",
                        localFile
                    )
                }.getOrNull()
            } else {
                null
            }
        } ?: current.downloadedApkUri?.let { runCatching { Uri.parse(it) }.getOrNull() }

        if (apkUri == null) {
            return if (openDownloadsFolder(activityContext)) {
                ApkInstallResult.OPENED_DOWNLOADS_FALLBACK
            } else {
                ApkInstallResult.FAILED
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activityContext.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activityContext.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                activityContext.startActivity(settingsIntent)
                ApkInstallResult.NEEDS_UNKNOWN_SOURCES_PERMISSION
            } catch (e: Exception) {
                AppDiagnosticsLogger.logError("Updates", "Could not open Install Unknown Apps settings", e)
                if (openDownloadsFolder(activityContext)) ApkInstallResult.OPENED_DOWNLOADS_FALLBACK else ApkInstallResult.FAILED
            }
        }

        return try {
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activityContext.startActivity(installIntent)
            ApkInstallResult.LAUNCHED_INSTALLER
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("Updates", "Direct APK installer launch failed", e)
            if (openDownloadsFolder(activityContext)) {
                ApkInstallResult.OPENED_DOWNLOADS_FALLBACK
            } else {
                ApkInstallResult.FAILED
            }
        }
    }

    /**
     * Opens the system Downloads app as a fallback if direct APK installation cannot launch.
     */
    fun openDownloadsFolder(context: Context): Boolean {
        return try {
            val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("Updates", "Could not open Downloads folder", e)
            false
        }
    }

    /**
     * Opens the verified GitHub Release page in the system browser as a secondary fallback.
     */
    fun openExternalReleaseUrl(context: Context, release: GitHubReleaseInfo): Boolean {
        val targetUrl = release.releasePageUrl.takeIf { isVerifiedGitHubUrl(it) }
            ?: release.apkDownloadUrl?.takeIf { isVerifiedGitHubUrl(it) }
            ?: return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("Updates", "Failed to open GitHub release URL", e)
            false
        }
    }

    /**
     * Links the peer's repo if needed, fetches the latest GitHub release inside OurCall,
     * opens the in-app Update Screen, and starts the in-app download with progress bar.
     */
    fun startPeerSuggestedInAppUpdate(
        peerRepoSlug: String,
        fallbackLocalRepoSlug: String,
        onError: (String) -> Unit
    ) {
        val resolvedSlug = normalizeRepoSlug(
            peerRepoSlug.ifBlank { fallbackLocalRepoSlug }.ifBlank { BuildConfig.GITHUB_REPO }
        )
        if (!isValidRepoSlug(resolvedSlug)) {
            onError("Link your GitHub repo in Settings to download the update inside OurCall")
            return
        }
        scope.launch {
            if (isValidRepoSlug(peerRepoSlug) && fallbackLocalRepoSlug.isBlank()) {
                repository.setGithubRepoSlug(resolvedSlug)
            }
            val existing = _state.value.availableUpdate
                ?.takeIf { normalizeRepoSlug(it.repoSlug).equals(resolvedSlug, ignoreCase = true) }
            val release = existing ?: fetchLatestRelease(resolvedSlug)
            if (release != null) {
                _state.update {
                    it.copy(
                        availableUpdate = release,
                        shouldPromptScreen = true,
                        downloadError = null
                    )
                }
                startInAppDownload(release)
            } else {
                withContext(Dispatchers.Main.immediate) {
                    onError("Could not fetch latest release from $resolvedSlug")
                }
            }
        }
    }

    private suspend fun checkForUpdatesInternal(manual: Boolean): String {
        val settings = repository.settingsFlow.first()
        val slug = resolveEffectiveRepoSlug(settings.githubRepoSlug, fetchRemoteLive = true)
        if (!REPO_SLUG_REGEX.matches(slug)) {
            val msg = "No GitHub update source configured yet."
            if (manual) {
                _state.update { it.copy(isChecking = false, statusMessage = msg) }
            }
            return msg
        }

        _state.update { it.copy(isChecking = true) }
        return try {
            val release = fetchLatestRelease(slug)
            val now = System.currentTimeMillis()
            if (release == null) {
                val msg = "No GitHub releases published yet for $slug"
                _state.update {
                    it.copy(
                        isChecking = false,
                        lastCheckedMillis = now,
                        statusMessage = msg
                    )
                }
                return msg
            }

            val isNewer = isRemoteReleaseNewer(release)
            val isSkipped = !manual && settings.skippedUpdateId == release.releaseKey

            if (isNewer) {
                val shouldPop = manual || !isSkipped
                _state.update {
                    it.copy(
                        isChecking = false,
                        availableUpdate = release,
                        shouldPromptScreen = shouldPop,
                        lastCheckedMillis = now,
                        statusMessage = "New update available: ${release.title}"
                    )
                }
                if (!manual && !isSkipped && lastNotifiedReleaseKey != release.releaseKey) {
                    lastNotifiedReleaseKey = release.releaseKey
                    postUpdateNotification(release)
                }
                "Update available: ${release.title}"
            } else {
                val msg = "You're up to date (v${BuildConfig.VERSION_NAME})"
                _state.update {
                    it.copy(
                        isChecking = false,
                        availableUpdate = null,
                        shouldPromptScreen = false,
                        lastCheckedMillis = now,
                        statusMessage = msg
                    )
                }
                msg
            }
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("Updates", "GitHub update check failed", e, "repo=$slug")
            val msg = "Unable to reach GitHub right now (offline or rate-limited)"
            _state.update {
                it.copy(
                    isChecking = false,
                    statusMessage = if (manual) msg else it.statusMessage
                )
            }
            msg
        }
    }

    private fun fetchLatestRelease(repoSlug: String): GitHubReleaseInfo? {
        val candidates = mutableListOf<GitHubReleaseInfo>()

        val latestJson = requestGitHubJson("https://api.github.com/repos/$repoSlug/releases/latest")
        if (latestJson != null && latestJson.trimStart().startsWith("{")) {
            parseReleaseJson(repoSlug, JSONObject(latestJson))?.let { candidates.add(it) }
        }

        // Also inspect up to 5 recent non-draft releases so pre-releases or out-of-order tags are never missed
        val listJson = requestGitHubJson("https://api.github.com/repos/$repoSlug/releases?per_page=5")
        if (listJson != null && listJson.trimStart().startsWith("[")) {
            val arr = JSONArray(listJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false)) continue
                parseReleaseJson(repoSlug, obj)?.let { candidates.add(it) }
            }
        }

        if (candidates.isNotEmpty()) {
            return candidates.maxWithOrNull { a, b -> compareReleases(a, b) }
        }

        // Rate-limit-free fallback: follow github.com/{owner}/{repo}/releases/latest 302 redirect header
        return fetchLatestReleaseViaRedirect(repoSlug)
    }

    private fun parseReleaseJson(repoSlug: String, releaseObj: JSONObject): GitHubReleaseInfo? {
        val htmlUrl = releaseObj.optString("html_url", "")
        if (!isVerifiedGitHubUrl(htmlUrl)) return null

        val tagName = releaseObj.optString("tag_name", "latest")
        val title = releaseObj.optString("name", "").ifBlank { "OurCall $tagName" }
        val body = releaseObj.optString("body", "").trim()
        val publishedIso = releaseObj.optString("published_at", "")

        var apkUrl: String? = null
        var apkSize = 0L
        var assetUpdatedIso = publishedIso
        val assets = releaseObj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val downloadUrl = asset.optString("browser_download_url", "")
                if (name.endsWith(".apk", ignoreCase = true) && isVerifiedGitHubUrl(downloadUrl)) {
                    apkUrl = downloadUrl
                    apkSize = asset.optLong("size", 0L)
                    assetUpdatedIso = asset.optString("updated_at", publishedIso).ifBlank { publishedIso }
                    break
                }
            }
        }

        val parsedVersionName = parseVersionName(tagName, title, body)
        val parsedVersionCode = parseVersionCode(body)
        val parsedBuild = parseBuildNumber(tagName, title, body)
        val publishedMs = parseIso8601Millis(assetUpdatedIso).takeIf { it > 0L }
            ?: parseIso8601Millis(publishedIso)
        val releaseKey = "${tagName}_${parsedVersionName}_${parsedVersionCode}_${parsedBuild}_${assetUpdatedIso}"

        return GitHubReleaseInfo(
            releaseKey = releaseKey,
            repoSlug = repoSlug,
            title = title,
            tagName = tagName,
            versionName = parsedVersionName.ifBlank { tagName.removePrefix("v") },
            versionCode = parsedVersionCode,
            buildNumber = parsedBuild,
            releaseNotes = body.ifBlank { "New OurCall release published on GitHub." },
            releasePageUrl = htmlUrl,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            publishedAtIso = assetUpdatedIso,
            publishedAtMillis = publishedMs
        )
    }

    /**
     * Rate-limit-free fallback when api.github.com returns 403/429 (60 req/hr unauthenticated limit).
     * Inspects the 302 Location redirect from `https://github.com/{owner}/{repo}/releases/latest`,
     * e.g. `https://github.com/owner/repo/releases/tag/v1.3.0.14`.
     */
    private fun fetchLatestReleaseViaRedirect(repoSlug: String): GitHubReleaseInfo? {
        val conn = (URL("https://github.com/$repoSlug/releases/latest").openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "OurCall-Android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            val location = conn.getHeaderField("Location").orEmpty()
            if (code !in 300..399 || !location.contains("/releases/tag/")) {
                return null
            }
            val tag = location.substringAfter("/releases/tag/").substringBefore("?").substringBefore("#").trim()
            if (tag.isBlank() || !isVerifiedGitHubUrl(location)) return null

            val parsedVersionName = parseVersionName(tag, "", "")
            val parsedBuild = parseBuildNumber(tag, "", "")
            val normalizedVersion = parsedVersionName.ifBlank { tag.removePrefix("v") }
            val expectedApkUrl = "https://github.com/$repoSlug/releases/download/$tag/OurCall-$tag.apk"
            val verifiedApkUrl = expectedApkUrl.takeIf { urlExists(it) }

            GitHubReleaseInfo(
                releaseKey = "${tag}_${normalizedVersion}_0_${parsedBuild}_redirect",
                repoSlug = repoSlug,
                title = "OurCall $tag",
                tagName = tag,
                versionName = normalizedVersion,
                versionCode = 0,
                buildNumber = parsedBuild,
                releaseNotes = "New OurCall release $tag is available on GitHub Releases.",
                releasePageUrl = location,
                apkDownloadUrl = verifiedApkUrl,
                apkSizeBytes = 0L,
                publishedAtIso = "",
                publishedAtMillis = 0L
            )
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun urlExists(urlStr: String): Boolean {
        if (!isVerifiedGitHubUrl(urlStr)) return false
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("User-Agent", "OurCall-Android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            conn.responseCode in 200..399
        } catch (_: Exception) {
            false
        } finally {
            conn.disconnect()
        }
    }

    private fun compareReleases(a: GitHubReleaseInfo, b: GitHubReleaseInfo): Int {
        if (a.versionCode > 0 && b.versionCode > 0 && a.versionCode != b.versionCode) {
            return a.versionCode.compareTo(b.versionCode)
        }
        val ta = parseVersionTuple(a.versionName)
        val tb = parseVersionTuple(b.versionName)
        if (ta != null && tb != null) {
            val cmp = compareVersionTuples(ta, tb)
            if (cmp != 0) return cmp
        }
        if (a.buildNumber != b.buildNumber) {
            return a.buildNumber.compareTo(b.buildNumber)
        }
        return a.publishedAtMillis.compareTo(b.publishedAtMillis)
    }

    private fun requestGitHubJson(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "OurCall-Android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            if (code in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseVersionName(tagName: String, title: String, body: String): String {
        val match = SEMVER_REGEX.find(tagName) ?: SEMVER_REGEX.find(title) ?: SEMVER_REGEX.find(body)
        if (match != null) {
            val major = match.groupValues[1]
            val minor = match.groupValues[2]
            val patch = match.groupValues[3]
            val build = match.groupValues.getOrNull(4).orEmpty()
            return if (build.isNotBlank()) "$major.$minor.$patch.$build" else "$major.$minor.$patch"
        }
        return ""
    }

    private fun parseVersionCode(body: String): Int {
        return VERSION_CODE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun parseBuildNumber(tagName: String, title: String, body: String): Int {
        BUILD_NUMBER_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        val match = SEMVER_REGEX.find(tagName) ?: SEMVER_REGEX.find(title)
        match?.groupValues?.getOrNull(4)?.toIntOrNull()?.let { return it }
        return 0
    }

    private fun parseVersionTuple(versionStr: String): List<Int>? {
        val match = SEMVER_REGEX.find(versionStr) ?: return null
        return listOf(
            match.groupValues[1].toIntOrNull() ?: 0,
            match.groupValues[2].toIntOrNull() ?: 0,
            match.groupValues[3].toIntOrNull() ?: 0,
            match.groupValues.getOrNull(4)?.toIntOrNull() ?: 0
        )
    }

    private fun compareVersionTuples(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val va = a.getOrElse(i) { 0 }
            val vb = b.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun isRemoteReleaseNewer(remote: GitHubReleaseInfo): Boolean {
        // 1. Primary: exact Android versionCode comparison
        val localCode = BuildConfig.OURCALL_VERSION_CODE
        if (remote.versionCode > 0) {
            return remote.versionCode > localCode
        }
        // 2. Semantic version tuple comparison (e.g. 1.1.0.5 vs 1.1.0 or 1.2.0 vs 1.1.0.9)
        val remoteTuple = parseVersionTuple(remote.versionName)
        val localTuple = parseVersionTuple(BuildConfig.VERSION_NAME)
        if (remoteTuple != null && localTuple != null) {
            val cmp = compareVersionTuples(remoteTuple, localTuple)
            if (cmp != 0) return cmp > 0
        }
        // 3. Fallback: CI build number comparison
        val localBuild = BuildConfig.OURCALL_BUILD_NUMBER
        if (remote.buildNumber > 0) {
            if (remote.buildNumber > localBuild) return true
            if (remote.buildNumber < localBuild) return false
        }
        // 4. Last fallback: release asset upload time vs app install time (+2 min grace)
        val installedAt = getInstalledUpdateTimeMillis()
        return remote.publishedAtMillis > installedAt + 120_000L
    }

    private fun getInstalledUpdateTimeMillis(): Long {
        return try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pkgInfo.lastUpdateTime
        } catch (_: Exception) {
            0L
        }
    }

    private fun parseIso8601Millis(iso: String): Long {
        if (iso.isBlank()) return 0L
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            fmt.parse(iso)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_UPDATES,
                "App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when a new OurCall release is published on GitHub"
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun postUpdateNotification(release: GitHubReleaseInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE, true)
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_UPDATE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("OurCall Update Available")
            .setContentText("${release.title} is ready on GitHub. Tap to view & install.")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_UPDATE, notification)
        } catch (_: SecurityException) {
        }
    }
}
