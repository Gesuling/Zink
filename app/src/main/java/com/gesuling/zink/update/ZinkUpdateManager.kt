package com.gesuling.zink.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gesuling.zink.R
import com.gesuling.zink.ui.settings.compareVersions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class GitHubRelease(
    val tagName: String,
    val name: String,
    val body: String,
    val apkUrl: String?,
    val prerelease: Boolean,
    val draft: Boolean
)

data class GitHubReleaseHistoryItem(
    val tagName: String,
    val name: String,
    val body: String,
    val publishedAt: String
)

object ZinkUpdateManager {
    private const val GITHUB_LATEST_RELEASE_URL = "https://api.github.com/repos/Gesuling/Zink/releases/latest"
    private const val CHANNEL_ID = "zink_updates"
    private const val PREFS_NAME = "zink_update_prefs"
    private const val KEY_SUPPRESSED_VERSION = "suppressed_version"
    const val NOTIFICATION_ID = 1001
    const val ACTION_UPDATE = "ACTION_UPDATE"
    const val ACTION_LATER = "ACTION_LATER"

    private val isDownloading = AtomicBoolean(false)

    fun createNotificationChannel(context: Context) {
        val name = "ZINK Updates"
        val descriptionText = "Notifications for new ZINK releases"
        val importance = NotificationManager.IMPORTANCE_DEFAULT
        val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
            description = descriptionText
        }
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }

    suspend fun fetchLatestRelease(): GitHubRelease? = withContext(Dispatchers.IO) {
        try {
            val url = URL(GITHUB_LATEST_RELEASE_URL)
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.connectTimeout = 10000
            connection.readTimeout = 10000

            if (connection.responseCode == 200) {
                val responseString = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(responseString)
                val tagName = json.optString("tag_name", "")
                val name = json.optString("name", tagName)
                val body = json.optString("body", "New ZINK update available.")
                val prerelease = json.optBoolean("prerelease", false)
                val draft = json.optBoolean("draft", false)

                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val browserDownloadUrl = asset.optString("browser_download_url", "")
                        if (browserDownloadUrl.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = browserDownloadUrl
                            break
                        }
                    }
                }
                GitHubRelease(tagName, name, body, apkUrl, prerelease, draft)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchReleaseHistory(context: Context): List<GitHubReleaseHistoryItem> =
        withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences(
                "zink_changelog_prefs",
                Context.MODE_PRIVATE
            )

            fun parseReleases(rawJson: String): List<GitHubReleaseHistoryItem> {
                val array = org.json.JSONArray(rawJson)
                return buildList {
                    for (i in 0 until array.length()) {
                        val release = array.getJSONObject(i)
                        if (!release.optBoolean("draft", false)) {
                            val tag = release.optString("tag_name", "")
                            if (tag.isNotBlank()) {
                                add(
                                    GitHubReleaseHistoryItem(
                                        tagName = tag,
                                        name = release.optString("name", tag),
                                        body = release.optString("body", ""),
                                        publishedAt = release.optString("published_at", "")
                                    )
                                )
                            }
                        }
                    }
                }.sortedByDescending { it.publishedAt }
            }

            try {
                val connection = URL(
                    "https://api.github.com/repos/Gesuling/Zink/releases?per_page=100"
                ).openConnection() as HttpURLConnection

                try {
                    connection.requestMethod = "GET"
                    connection.setRequestProperty("Accept", "application/vnd.github+json")
                    connection.connectTimeout = 10000
                    connection.readTimeout = 15000

                    if (connection.responseCode == 200) {
                        val response = connection.inputStream.bufferedReader().use {
                            it.readText()
                        }
                        val releases = parseReleases(response)
                        prefs.edit {
                            putString("release_history_json", response)
                        }
                        releases
                    } else {
                        prefs.getString("release_history_json", null)
                            ?.let { parseReleases(it) }
                            ?: emptyList()
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (_: Exception) {
                runCatching {
                    prefs.getString("release_history_json", null)
                        ?.let { parseReleases(it) }
                        ?: emptyList()
                }.getOrDefault(emptyList())
            }
        }

    fun isNewVersionAvailable(context: Context, remoteTag: String): Boolean {
        val installedVersion = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
        return compareVersions(remoteTag, installedVersion) > 0
    }

    fun isNewVersionAvailableWithVersion(remoteTag: String, installedVersion: String): Boolean {
        return compareVersions(remoteTag, installedVersion) > 0
    }

    fun isSuppressed(context: Context, version: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SUPPRESSED_VERSION, null) == version
    }

    fun suppressVersion(context: Context, version: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_SUPPRESSED_VERSION, version)
        }
    }

    fun formatNotificationTitle(tagName: String): String {
        val version = if (tagName.startsWith("v", ignoreCase = true)) tagName else "v$tagName"
        return "ZINK $version Available"
    }

    fun showUpdateNotification(context: Context, release: GitHubRelease) {
        if (isDownloading.get()) return
        createNotificationChannel(context)

        val updateIntent = Intent(context, com.gesuling.zink.MainActivity::class.java).apply {
            action = ACTION_UPDATE
            putExtra("apk_url", release.apkUrl ?: "")
            putExtra("version", release.tagName)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val updatePendingIntent = PendingIntent.getActivity(
            context, 0, updateIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val laterIntent = Intent(context, com.gesuling.zink.MainActivity::class.java).apply {
            action = ACTION_LATER
            putExtra("version", release.tagName)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val laterPendingIntent = PendingIntent.getActivity(
            context, 1, laterIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_mark)
            .setContentTitle(formatNotificationTitle(release.tagName))
            .setContentText("A new version of ZINK is available.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .addAction(R.drawable.ic_launcher_mark, "Update", updatePendingIntent)
            .addAction(R.drawable.ic_launcher_mark, "Later", laterPendingIntent)
            .build()

        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun getPackageVersionCode(packageInfo: PackageInfo): Long {
        @Suppress("DEPRECATION")
        return packageInfo.versionCode.toLong()
    }

    private fun getCertSha256Digests(signatures: Array<Signature>): Set<String> {
        val md = MessageDigest.getInstance("SHA-256")
        return signatures.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /**
     * Certificate Rotation Policy:
     * ZINK does not support certificate rotation; all official release updates must be signed
     * with the exact same signing certificate identity (matching SHA-256 certificate digest set)
     * as the currently installed application. Any mismatch, missing signing data, or unauthorized
     * signature is strictly rejected.
     */
    fun verifyApkSignature(context: Context, apkFile: File): Boolean {
        try {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }

            val archiveInfo = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
            val installedInfo = context.packageManager.getPackageInfo(context.packageName, flags)

            val archiveSigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.signingInfo?.let { signingInfo ->
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners
                    } else {
                        signingInfo.signingCertificateHistory
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.signatures
            }

            val installedSigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                installedInfo.signingInfo?.let { signingInfo ->
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners
                    } else {
                        signingInfo.signingCertificateHistory
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                installedInfo.signatures
            }

            if (archiveSigs == null || installedSigs == null || archiveSigs.size == 0 || installedSigs.size == 0) {
                return false
            }

            val archiveDigests = getCertSha256Digests(archiveSigs)
            val installedDigests = getCertSha256Digests(installedSigs)

            return archiveDigests.isNotEmpty() && archiveDigests == installedDigests
        } catch (_: Exception) {
            return false
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit,
        onSuccess: (File) -> Unit,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (!isDownloading.compareAndSet(false, true)) {
            onError("Download already in progress")
            return@withContext
        }

        val appContext = context.applicationContext
        val updatesDir = File(appContext.cacheDir, "updates")
        if (!updatesDir.exists()) {
            updatesDir.mkdirs()
        }
        val tempFile = File(updatesDir, "zink_update_temp.apk")
        val targetFile = File(updatesDir, "zink_update.apk")

        try {
            if (tempFile.exists()) tempFile.delete()
            if (targetFile.exists()) targetFile.delete()

            val url = URL(apkUrl)
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            connection.requestMethod = "GET"

            if (connection.responseCode !in 200..299) {
                isDownloading.set(false)
                onError("HTTP error code: ${connection.responseCode}")
                return@withContext
            }

            val totalBytes = connection.contentLength.toFloat()
            var downloadedBytes = 0L

            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8192)
                    var bytesRead = input.read(buffer)
                    while (bytesRead >= 0) {
                        output.write(buffer, 0, bytesRead)
                        downloadedBytes += bytesRead
                        if (totalBytes > 0) {
                            onProgress((downloadedBytes / totalBytes).coerceIn(0f, 1f))
                        }
                        bytesRead = input.read(buffer)
                    }
                }
            }

            if (!tempFile.exists() || tempFile.length() <= 0) {
                isDownloading.set(false)
                onError("Downloaded APK file is empty or missing")
                return@withContext
            }

            val pkgInfo = appContext.packageManager.getPackageArchiveInfo(tempFile.absolutePath, 0)
            if (pkgInfo == null || pkgInfo.packageName != appContext.packageName) {
                tempFile.delete()
                isDownloading.set(false)
                onError("Invalid APK package name or corrupted file")
                return@withContext
            }

            val installedInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            val installedVersionCode = getPackageVersionCode(installedInfo)
            val downloadedVersionCode = getPackageVersionCode(pkgInfo)

            if (downloadedVersionCode <= installedVersionCode) {
                tempFile.delete()
                isDownloading.set(false)
                onError("Downloaded APK version code ($downloadedVersionCode) is not newer than installed version ($installedVersionCode)")
                return@withContext
            }

            if (!verifyApkSignature(appContext, tempFile)) {
                tempFile.delete()
                isDownloading.set(false)
                onError("APK signature verification failed or mismatch with installed app")
                return@withContext
            }

            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            isDownloading.set(false)
            onSuccess(targetFile)
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            isDownloading.set(false)
            if (e is CancellationException) {
                throw e
            }
            onError(e.localizedMessage ?: "Download failed")
        }
    }

    fun installApk(context: Context, file: File, onError: (String) -> Unit) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                onError("Unknown app installation permission required. Please enable it in Settings.")
                try {
                    val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(settingsIntent)
                } catch (_: Exception) {}
                return
            }

            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            onError("Failed to launch installer: ${e.localizedMessage}")
        }
    }

    fun schedulePeriodicCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val workRequest = PeriodicWorkRequestBuilder<ZinkUpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "ZinkUpdateCheckWork",
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )
    }
}

class ZinkUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val release = ZinkUpdateManager.fetchLatestRelease() ?: return Result.retry()
        if (!release.draft && !release.prerelease) {
            if (ZinkUpdateManager.isNewVersionAvailable(applicationContext, release.tagName)) {
                if (!ZinkUpdateManager.isSuppressed(applicationContext, release.tagName)) {
                    ZinkUpdateManager.showUpdateNotification(applicationContext, release)
                }
            }
        }
        return Result.success()
    }
}

sealed interface UpdateUiEvent {
    data class ReadyToInstall(val file: File) : UpdateUiEvent
    data class Error(val message: String) : UpdateUiEvent
}

class ZinkUpdateViewModel : ViewModel() {
    private val _updateEvent = MutableStateFlow<UpdateUiEvent?>(null)
    val updateEvent: StateFlow<UpdateUiEvent?> = _updateEvent.asStateFlow()

    fun clearEvent() {
        _updateEvent.value = null
    }

    fun startUpdateDownload(context: Context, apkUrl: String, version: String) {
        val appContext = context.applicationContext
        if (!apkUrl.startsWith("https://")) {
            _updateEvent.value = UpdateUiEvent.Error("No valid update APK URL found")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            ZinkUpdateManager.downloadAndInstallApk(
                context = appContext,
                apkUrl = apkUrl,
                onProgress = {},
                onSuccess = { targetFile ->
                    if (version.isNotBlank()) {
                        ZinkUpdateManager.suppressVersion(appContext, version)
                    }
                    _updateEvent.value = UpdateUiEvent.ReadyToInstall(targetFile)
                },
                onError = { error ->
                    _updateEvent.value = UpdateUiEvent.Error(error)
                }
            )
        }
    }
}



@Composable
fun ZinkUpdateDialog(
    release: GitHubRelease,
    currentVersion: String,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    isDownloading: Boolean,
    downloadProgress: Float
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("ZINK ${release.tagName} Available")
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Current version: $currentVersion")
                Text("New version: ${release.tagName}")
                SelectionContainer {
                    Text(
                        text = release.body,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (isDownloading) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Downloading update... ${(downloadProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDownload,
                enabled = !isDownloading
            ) {
                Text(if (isDownloading) "Downloading..." else "Download & Install")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDownloading
            ) {
                Text("Later")
            }
        }
    )
}
