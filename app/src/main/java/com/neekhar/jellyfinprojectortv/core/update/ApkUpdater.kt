package com.neekhar.jellyfinprojectortv.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        val a = preRelease
        val b = other.preRelease
        if (a == b) return 0
        if (a == null) return 1
        if (b == null) return -1
        return a.compareTo(b)
    }
}

data class ApkRelease(
    val versionName: String,
    val tagName: String,
    val downloadUrl: String,
    val assetName: String,
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val sha256SumsUrl: String? = null,
    val releaseNotes: String? = null,
)

sealed interface ApkUpdateState {
    data object Idle : ApkUpdateState
    data object Checking : ApkUpdateState
    data class UpToDate(val currentVersion: String, val latestVersion: String) : ApkUpdateState
    data class UpdateAvailable(val release: ApkRelease) : ApkUpdateState
    data class Downloading(
        val release: ApkRelease,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progress: Float,
    ) : ApkUpdateState
    data class Verifying(val release: ApkRelease) : ApkUpdateState
    data class ReadyToInstall(val release: ApkRelease, val apkFile: File) : ApkUpdateState
    data class Error(val message: String) : ApkUpdateState
}

sealed interface InstallLaunchResult {
    data object Launched : InstallLaunchResult
    data class PermissionRequired(val settingsIntent: Intent) : InstallLaunchResult
    data class Failed(val message: String) : InstallLaunchResult
}

object ApkUpdateLogic {
    const val GITHUB_REPO = "ayushneekhar/jellyfin-projector-tv"
    private val SEMVER_RE = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z.-]+))?$")
    private val SHA256_HEX_RE = Regex("^[0-9a-fA-F]{64}$")
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun githubLatestReleaseApiUrl(repo: String = GITHUB_REPO): String =
        "https://api.github.com/repos/$repo/releases/latest"

    fun parseSemanticVersion(raw: String): SemanticVersion? {
        val m = SEMVER_RE.matchEntire(raw.trim()) ?: return null
        val major = m.groupValues[1].toIntOrNull() ?: return null
        val minor = m.groupValues[2].toIntOrNull() ?: return null
        val patch = m.groupValues[3].toIntOrNull() ?: return null
        val pre = m.groupValues[4].takeIf { it.isNotEmpty() }
        return SemanticVersion(major, minor, patch, pre)
    }

    fun isNewerVersion(currentVersion: String, remoteVersion: String): Boolean {
        val cur = parseSemanticVersion(currentVersion)
        val rem = parseSemanticVersion(remoteVersion)
        if (cur != null && rem != null) return rem > cur
        return false
    }

    fun parseGithubReleaseJson(status: Int, body: String): Result<ApkRelease> {
        if (status !in 200..299) {
            return Result.failure(IllegalStateException("Couldn't check releases (HTTP $status)"))
        }
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return Result.failure(IllegalStateException("Invalid GitHub release payload"))

        val tagName = (root["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val parsedVer = parseSemanticVersion(tagName)
            ?: return Result.failure(IllegalStateException("Release tag is not valid semver: $tagName"))

        val assets = runCatching { root["assets"]?.jsonArray.orEmpty() }.getOrDefault(emptyList())
            .mapNotNull { runCatching { it.jsonObject }.getOrNull() }

        val apkAsset = assets.firstOrNull { obj ->
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            name.endsWith("-release.apk")
        } ?: assets.firstOrNull { obj ->
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            name.endsWith(".apk") && !name.contains("debug")
        } ?: assets.firstOrNull { obj ->
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            name.endsWith(".apk")
        } ?: return Result.failure(IllegalStateException("Latest release has no APK asset"))

        val assetName = (apkAsset["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val downloadUrl = (apkAsset["browser_download_url"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.startsWith("https://") }
            ?: return Result.failure(IllegalStateException("APK asset missing download URL"))
        val sizeBytes = (apkAsset["size"] as? JsonPrimitive)?.longOrNull ?: 0L
        val rawDigest = (apkAsset["digest"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val sha256 = rawDigest.removePrefix("sha256:").takeIf { SHA256_HEX_RE.matches(it) }.orEmpty()

        val sha256SumsUrl = assets.firstOrNull { obj ->
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            name == "sha256sums.txt"
        }?.let { obj ->
            (obj["browser_download_url"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.startsWith("https://") }
        }

        val notes = (root["body"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedVersion = buildString {
            append("${parsedVer.major}.${parsedVer.minor}.${parsedVer.patch}")
            if (parsedVer.preRelease != null) append("-${parsedVer.preRelease}")
        }

        return Result.success(
            ApkRelease(
                versionName = normalizedVersion,
                tagName = tagName,
                downloadUrl = downloadUrl,
                assetName = assetName,
                sizeBytes = sizeBytes,
                sha256 = sha256,
                sha256SumsUrl = sha256SumsUrl,
                releaseNotes = notes,
            ),
        )
    }

    fun parseSha256FromSums(sumsText: String, assetName: String): String {
        val cleanTarget = assetName.trim()
        if (cleanTarget.isEmpty()) return ""
        for (line in sumsText.lineSequence()) {
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size == 2) {
                val hash = parts[0].trim()
                val file = parts[1].trim().removePrefix("*").substringAfterLast('/')
                if (file.equals(cleanTarget, ignoreCase = true) && SHA256_HEX_RE.matches(hash)) {
                    return hash.lowercase()
                }
            }
        }
        return ""
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream().buffered(), md).use { stream ->
            val buf = ByteArray(64 * 1024)
            while (stream.read(buf) != -1) {
                // streaming digest
            }
        }
        val hex = "0123456789abcdef"
        val digest = md.digest()
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xff
            sb.append(hex[v ushr 4])
            sb.append(hex[v and 0x0f])
        }
        return sb.toString()
    }

    fun verifySha256(file: File, expectedSha256: String): Boolean {
        val clean = expectedSha256.trim().removePrefix("sha256:").lowercase()
        if (!SHA256_HEX_RE.matches(clean) || !file.isFile) return false
        return sha256Hex(file).equals(clean, ignoreCase = true)
    }
}

class ApkUpdater(
    private val context: Context,
    private val baseOkHttpClient: OkHttpClient,
    private val repo: String = ApkUpdateLogic.GITHUB_REPO,
) {
    private val appCtx = context.applicationContext
    private val fileProviderAuthority = "${appCtx.packageName}.fileprovider"
    private val _state = MutableStateFlow<ApkUpdateState>(ApkUpdateState.Idle)
    val state: StateFlow<ApkUpdateState> = _state.asStateFlow()
    private val downloadMutex = Mutex()

    fun installedVersionName(): String = try {
        appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName ?: "0.0.0"
    } catch (_: Exception) {
        "0.0.0"
    }

    suspend fun checkForUpdate(silent: Boolean = false): Result<ApkRelease?> {
        if (!silent) {
            _state.value = ApkUpdateState.Checking
        }
        val currentVersion = installedVersionName()
        return withContext(Dispatchers.IO) {
            try {
                val (status, body) = fetchText(ApkUpdateLogic.githubLatestReleaseApiUrl(repo), timeoutSec = 10)
                val parsed = ApkUpdateLogic.parseGithubReleaseJson(status, body).getOrThrow()
                val hasUpdate = ApkUpdateLogic.isNewerVersion(currentVersion, parsed.versionName)
                if (hasUpdate) {
                    _state.value = ApkUpdateState.UpdateAvailable(parsed)
                    Result.success(parsed)
                } else {
                    if (!silent || _state.value !is ApkUpdateState.UpdateAvailable) {
                        _state.value = ApkUpdateState.UpToDate(currentVersion, parsed.versionName)
                    }
                    Result.success(null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!silent) {
                    _state.value = ApkUpdateState.Error(e.message ?: "Update check failed")
                }
                Result.failure(e)
            }
        }
    }

    suspend fun downloadAndPrepare(release: ApkRelease): Result<File> = withContext(Dispatchers.IO) {
        if (!downloadMutex.tryLock()) {
            return@withContext Result.failure(IllegalStateException("Download already in progress"))
        }
        val updatesDir = File(appCtx.cacheDir, "apk-updates").apply { mkdirs() }
        val safeName = "jellyfin-projector-tv-${release.versionName}.apk"
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val targetFile = File(updatesDir, safeName)
        val partFile = File(updatesDir, "$safeName.part")

        try {
            updatesDir.listFiles()?.forEach { f ->
                if (f.name != targetFile.name && f.name != partFile.name) {
                    f.delete()
                }
            }

            // Resolve expected SHA-256 from asset digest or SHA256SUMS.txt (best-effort)
            val expectedSha = release.sha256.ifBlank {
                release.sha256SumsUrl?.let { sumsUrl ->
                    runCatching {
                        val (code, text) = fetchText(sumsUrl, timeoutSec = 8)
                        if (code in 200..299) ApkUpdateLogic.parseSha256FromSums(text, release.assetName) else ""
                    }.getOrDefault("")
                }.orEmpty()
            }

            if (targetFile.isFile && expectedSha.isNotBlank() && ApkUpdateLogic.verifySha256(targetFile, expectedSha)) {
                _state.value = ApkUpdateState.ReadyToInstall(release, targetFile)
                return@withContext Result.success(targetFile)
            }

            _state.value = ApkUpdateState.Downloading(
                release = release,
                bytesDownloaded = 0L,
                totalBytes = release.sizeBytes.coerceAtLeast(0L),
                progress = 0f,
            )

            val dlClient = baseOkHttpClient.newBuilder()
                .readTimeout(120, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

            val req = Request.Builder()
                .url(release.downloadUrl)
                .get()
                .header("Cache-Control", "no-cache")
                .build()

            dlClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("APK download failed (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IllegalStateException("Empty APK response")
                val total = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes.coerceAtLeast(0L)
                var downloaded = 0L
                var lastEmit = 0L
                val buf = ByteArray(32 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { out ->
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            if (downloaded - lastEmit >= 64 * 1024 || (total > 0L && downloaded >= total)) {
                                lastEmit = downloaded
                                val prog = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                _state.value = ApkUpdateState.Downloading(
                                    release = release,
                                    bytesDownloaded = downloaded,
                                    totalBytes = total,
                                    progress = prog,
                                )
                            }
                        }
                        out.flush()
                    }
                }
            }

            if (expectedSha.isNotBlank()) {
                _state.value = ApkUpdateState.Verifying(release)
                if (!ApkUpdateLogic.verifySha256(partFile, expectedSha)) {
                    partFile.delete()
                    val err = IllegalStateException("APK SHA-256 verification failed")
                    _state.value = ApkUpdateState.Error(err.message!!)
                    return@withContext Result.failure(err)
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            _state.value = ApkUpdateState.ReadyToInstall(release, targetFile)
            Result.success(targetFile)
        } catch (e: CancellationException) {
            partFile.delete()
            throw e
        } catch (e: Exception) {
            partFile.delete()
            _state.value = ApkUpdateState.Error(e.message ?: "APK download failed")
            Result.failure(e)
        } finally {
            downloadMutex.unlock()
        }
    }

    fun launchInstall(apkFile: File): InstallLaunchResult {
        if (!apkFile.isFile) {
            val msg = "Downloaded APK file is missing."
            _state.value = ApkUpdateState.Error(msg)
            return InstallLaunchResult.Failed(msg)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !appCtx.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appCtx.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return InstallLaunchResult.PermissionRequired(intent)
        }
        return try {
            val apkUri = FileProvider.getUriForFile(appCtx, fileProviderAuthority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appCtx.startActivity(intent)
            InstallLaunchResult.Launched
        } catch (e: Exception) {
            val msg = e.message ?: "Could not launch APK installer."
            _state.value = ApkUpdateState.Error(msg)
            InstallLaunchResult.Failed(msg)
        }
    }

    private fun fetchText(url: String, timeoutSec: Long): Pair<Int, String> {
        val reqClient = baseOkHttpClient.newBuilder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache")
            .build()
        reqClient.newCall(req).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }
}
