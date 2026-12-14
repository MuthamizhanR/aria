package com.solstice.app.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val tagName: String,
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkAssetApiUrl: String,
    val apkSizeBytes: Long,
    val releaseHtmlUrl: String
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val checkedTag: String = "") : AppUpdateState
    data class Available(val info: AppUpdateInfo) : AppUpdateState
    data class Downloading(val info: AppUpdateInfo, val progressPercent: Int) : AppUpdateState
    data class ReadyToInstall(val info: AppUpdateInfo, val apkPath: String) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

enum class InstallLaunchStatus {
    LAUNCHED,
    NEEDS_UNKNOWN_SOURCES_PERMISSION,
    FAILED
}

data class InstallLaunchResult(
    val status: InstallLaunchStatus,
    val detail: String = ""
)

/**
 * In-app APK auto-updater powered by GitHub Releases + Android's standard PackageInstaller.
 * Uses FileProvider + ACTION_VIEW (application/vnd.android.package-archive) with zero DCL.
 */
object AppUpdateManager {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Accepts "owner/repo", "https://github.com/owner/repo", or "https://github.com/owner/repo.git".
     */
    fun normalizeRepoSlug(raw: String): String {
        val trimmed = raw.trim().removeSuffix("/")
        if (trimmed.isBlank()) return ""
        val cleaned = trimmed
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removeSuffix(".git")
            .trim('/')
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else ""
    }

    /**
     * Parses a GitHub Releases API JSON payload and returns [AppUpdateInfo] ONLY if the
     * release contains an .apk asset and is strictly newer than the installed build.
     */
    fun parseGitHubReleaseJson(
        rawJson: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): AppUpdateInfo? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tagName.isBlank()) return null

        val body = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val assets = root["assets"]?.jsonArray.orEmpty()

        val apkAssets = assets.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!name.endsWith(".apk", ignoreCase = true)) return@mapNotNull null
            val browserUrl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val apiUrl = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            Triple(name, browserUrl, apiUrl to size)
        }
        if (apkAssets.isEmpty()) return null

        val chosen = apkAssets.firstOrNull { it.first.equals("solstice-latest.apk", ignoreCase = true) }
            ?: apkAssets.firstOrNull { it.first.contains("release", ignoreCase = true) }
            ?: apkAssets.first()

        val remoteVersionCode = extractVersionCode(tagName = tagName, body = body)
        val remoteVersionName = extractVersionName(tagName = tagName, body = body)

        val isNewer = when {
            remoteVersionCode > 0 -> remoteVersionCode > currentVersionCode
            else -> compareSemver(remoteVersionName, currentVersionName) > 0
        }
        if (!isNewer) return null

        val cleanNotes = body
            .lines()
            .filterNot { it.trim().startsWith("versionCode:", ignoreCase = true) || it.trim().startsWith("versionName:", ignoreCase = true) }
            .joinToString("\n")
            .trim()
            .ifBlank { "New Solstice update ($tagName) is ready to install." }

        return AppUpdateInfo(
            tagName = tagName,
            versionCode = remoteVersionCode,
            versionName = remoteVersionName,
            releaseNotes = cleanNotes,
            apkDownloadUrl = chosen.second,
            apkAssetApiUrl = chosen.third.first,
            apkSizeBytes = chosen.third.second,
            releaseHtmlUrl = htmlUrl
        )
    }

    private fun extractVersionCode(tagName: String, body: String): Int {
        Regex("""versionCode\s*[:=]\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(body)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.let { return it }

        Regex("""(?:^|[-_.])(?:b|build|vc)(\d+)$""", RegexOption.IGNORE_CASE)
            .find(tagName)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.let { return it }

        return 0
    }

    private fun extractVersionName(tagName: String, body: String): String {
        Regex("""versionName\s*[:=]\s*([0-9]+(?:\.[0-9]+)*)""", RegexOption.IGNORE_CASE)
            .find(body)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { return it }

        return tagName
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .trim()
            .ifBlank { tagName }
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    suspend fun checkForLatestRelease(
        repoSlugRaw: String,
        currentVersionCode: Int,
        currentVersionName: String,
        optionalToken: String = ""
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        val slug = normalizeRepoSlug(repoSlugRaw)
        if (slug.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Add your GitHub repo (owner/repo) in Settings to enable auto-updates.")
            )
        }
        runCatching {
            val reqBuilder = Request.Builder()
                .url("https://api.github.com/repos/$slug/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Solstice-Android-Updater")
            val token = optionalToken.trim()
            if (token.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }

            http.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 404) {
                    error("No GitHub Release found yet for $slug (or private repo needs a GitHub token).")
                }
                if (!resp.isSuccessful) {
                    error("GitHub Releases check failed (HTTP ${resp.code}).")
                }
                val body = resp.body?.string().orEmpty()
                parseGitHubReleaseJson(
                    rawJson = body,
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName
                )
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        optionalToken: String = "",
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val tempFile = File(updatesDir, "solstice-update.apk.part")
            val finalFile = File(updatesDir, "solstice-update.apk")
            if (tempFile.exists()) tempFile.delete()
            if (finalFile.exists()) finalFile.delete()

            val token = optionalToken.trim()
            val useApiAsset = token.isNotBlank() && info.apkAssetApiUrl.isNotBlank()
            val downloadUrl = if (useApiAsset) info.apkAssetApiUrl else info.apkDownloadUrl
            require(downloadUrl.startsWith("https://")) { "Invalid APK download URL." }

            val reqBuilder = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "Solstice-Android-Updater")
            if (useApiAsset) {
                reqBuilder.header("Authorization", "Bearer $token")
                reqBuilder.header("Accept", "application/octet-stream")
            }

            http.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("APK download failed (HTTP ${resp.code}).")
                }
                val body = resp.body ?: error("Empty APK download stream.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: info.apkSizeBytes
                var downloaded = 0L
                var lastReported = -1
                val buffer = ByteArray(32 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (tempFile.length() < 100_000L) {
                tempFile.delete()
                error("Downloaded APK appears incomplete (${tempFile.length()} bytes).")
            }
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(100)
            finalFile
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return InstallLaunchResult(InstallLaunchStatus.FAILED, "Update APK file is missing.")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(permIntent)
                InstallLaunchResult(
                    InstallLaunchStatus.NEEDS_UNKNOWN_SOURCES_PERMISSION,
                    "Enable \"Allow from this source\" for Solstice, then tap Install Now again."
                )
            }.getOrElse {
                InstallLaunchResult(InstallLaunchStatus.FAILED, "Could not open install permission settings.")
            }
        }

        return runCatching {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallLaunchResult(InstallLaunchStatus.LAUNCHED)
        }.getOrElse { e ->
            InstallLaunchResult(
                InstallLaunchStatus.FAILED,
                "Could not launch Android installer: ${e.message ?: "unknown error"}"
            )
        }
    }
}
