package com.calendarsync.app.data.remote.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.calendarsync.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name")
    val tagName: String,
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url")
    val htmlUrl: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String,
    val size: Long = 0L,
    @SerialName("content_type")
    val contentType: String? = null,
)

data class AvailableUpdate(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val apkName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val update: AvailableUpdate) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data object NoReleases : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Checks GitHub Releases for newer APKs, downloads them into app cache,
 * and launches Android's system package installer via FileProvider.
 */
@Singleton
class AppUpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient,
    private val json: Json,
) {
    private val httpClient: OkHttpClient = okHttpClient.newBuilder()
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var hasAutoCheckedThisSession: Boolean = false

    fun shouldAutoCheckThisSession(): Boolean {
        if (hasAutoCheckedThisSession) return false
        hasAutoCheckedThisSession = true
        return true
    }

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "CalendarSync/$currentVersion")
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> UpdateCheckResult.NoReleases
                    !response.isSuccessful -> UpdateCheckResult.Error(
                        "GitHub returned HTTP ${response.code} while checking for updates.",
                    )
                    else -> {
                        val body = response.body.string()
                        val release = json.decodeFromString<GitHubReleaseDto>(body)
                        val apkAsset = release.assets.firstOrNull {
                            it.name.endsWith(".apk", ignoreCase = true)
                        } ?: return@use UpdateCheckResult.Error(
                            "Release ${release.tagName} does not contain an APK asset.",
                        )

                        if (VersionComparator.isNewer(release.tagName, currentVersion)) {
                            UpdateCheckResult.UpdateAvailable(
                                AvailableUpdate(
                                    tagName = release.tagName,
                                    versionName = VersionComparator.normalize(release.tagName),
                                    releaseNotes = release.body.orEmpty().trim(),
                                    releaseUrl = release.htmlUrl.orEmpty(),
                                    apkName = apkAsset.name,
                                    downloadUrl = apkAsset.browserDownloadUrl,
                                    sizeBytes = apkAsset.size,
                                ),
                            )
                        } else {
                            UpdateCheckResult.UpToDate(currentVersion)
                        }
                    }
                }
            }
        }.getOrElse { err ->
            UpdateCheckResult.Error(err.message ?: "Failed to check for updates.")
        }
    }

    suspend fun downloadApk(
        update: AvailableUpdate,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        // Clean up any previously downloaded update APKs
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".apk", ignoreCase = true)) {
                file.delete()
            }
        }

        val safeName = update.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val targetFile = File(updatesDir, safeName)
        val request = Request.Builder()
            .url(update.downloadUrl)
            .header("User-Agent", "CalendarSync/${BuildConfig.VERSION_NAME}")
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed with HTTP ${response.code}.")
                }
                val body = response.body
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: update.sizeBytes
                var downloaded = 0L
                var lastReported = -1

                body.byteStream().use { input ->
                    targetFile.outputStream().use { output ->
                        val buffer = ByteArray(8 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct / 100f)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (targetFile.length() == 0L) {
                    throw IllegalStateException("Downloaded APK file is empty.")
                }
                onProgress(1f)
                targetFile
            }
        }.onFailure {
            targetFile.delete()
        }
    }

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createInstallIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    companion object {
        private const val UPDATES_DIR_NAME = "updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
