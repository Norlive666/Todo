package cn.norlive.focus.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AppUpdate(
    val version: String,
    val currentVersion: String,
    val notes: String,
    val releaseUrl: String,
    val downloadUrl: String?,
    val assetName: String,
    val assetSizeBytes: Long = 0L
)

data class DownloadMirror(
    val name: String,
    val prefix: String
)

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val sourceLabel: String
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

enum class InstallOutcome {
    LAUNCHED,
    NEED_PERMISSION,
    FAILED
}

object AppUpdater {
    const val RELEASES_URL = "https://github.com/Norlive666/Todo/releases"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/Norlive666/Todo/releases/latest"

    val DOMESTIC_MIRRORS: List<DownloadMirror> = listOf(
        DownloadMirror(name = "极速镜像 (ghfast)", prefix = "https://ghfast.top/"),
        DownloadMirror(name = "备用镜像 (gh-proxy)", prefix = "https://gh-proxy.com/")
    )

    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "ghfast.top",
        "gh-proxy.com",
        "mirror.ghproxy.com"
    )

    private val VERSION_REGEX = Regex("""^v?(\d+)\.(\d+)(?:\.(\d+))?(?:\+[\w.-]+)?$""")
    private const val API_TIMEOUT_MS = 7_000
    private const val DOWNLOAD_CONNECT_TIMEOUT_MS = 12_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 25_000
    private const val MAX_REDIRECTS = 5

    fun versionParts(value: String): List<Int>? {
        val match = VERSION_REGEX.matchEntire(value.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = if (match.groupValues[3].isEmpty()) 0 else match.groupValues[3].toIntOrNull() ?: return null
        return listOf(major, minor, patch)
    }

    fun isNewerVersion(latest: String, current: String): Boolean {
        val a = versionParts(latest) ?: return false
        val b = versionParts(current) ?: return false
        for (i in 0 until 3) {
            if (a[i] != b[i]) return a[i] > b[i]
        }
        return false
    }

    fun githubUrl(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return try {
            val uri = URI(value.trim())
            if (uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals("github.com", ignoreCase = true) &&
                uri.userInfo == null
            ) {
                uri.toASCIIString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isAllowedUrl(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return try {
            val uri = URI(value.trim())
            val host = uri.host?.lowercase() ?: return null
            if (uri.scheme.equals("https", ignoreCase = true) &&
                uri.userInfo == null &&
                host in ALLOWED_HOSTS
            ) {
                uri.toASCIIString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun toMirrorUrl(url: String, mirrorPrefix: String = DOMESTIC_MIRRORS.first().prefix): String {
        if (url.isBlank()) return ""
        return if (url.startsWith("https://github.com/")) "$mirrorPrefix$url" else url
    }

    fun sanitizeApkFileName(name: String, version: String): String {
        val cleaned = name.trim().replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        return if (cleaned.length >= 5 && cleaned.lowercase().endsWith(".apk")) {
            cleaned
        } else {
            val safeVer = version.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            "Focus_v$safeVer.apk"
        }
    }

    fun isValidApkHeader(buffer: ByteArray, length: Int): Boolean {
        return length >= 4 &&
            buffer[0] == 0x50.toByte() &&
            buffer[1] == 0x4B.toByte() &&
            buffer[2] == 0x03.toByte() &&
            buffer[3] == 0x04.toByte()
    }

    private data class ApkAsset(
        val name: String,
        val downloadUrl: String,
        val size: Long
    )

    fun parseReleaseJson(jsonText: String, currentVersion: String): AppUpdate? {
        val release = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw IllegalArgumentException("更新信息格式异常", e)
        }

        val tagName = if (release.isNull("tag_name")) "" else release.optString("tag_name", "")
        val assetsArray: JSONArray = release.optJSONArray("assets")
            ?: throw IllegalArgumentException("更新信息格式异常")
        if (versionParts(tagName) == null) {
            throw IllegalArgumentException("更新信息格式异常")
        }

        if (release.optBoolean("draft", false) ||
            release.optBoolean("prerelease", false) ||
            !isNewerVersion(tagName, currentVersion)
        ) {
            return null
        }

        val apkAssets = mutableListOf<ApkAsset>()
        for (i in 0 until assetsArray.length()) {
            val asset = assetsArray.optJSONObject(i) ?: continue
            val name = if (asset.isNull("name")) "" else asset.optString("name", "")
            val state = if (asset.isNull("state")) "" else asset.optString("state", "")
            val rawUrl = if (asset.isNull("browser_download_url")) null else asset.optString("browser_download_url", "")
            val validUrl = githubUrl(rawUrl)
            if (name.lowercase().endsWith(".apk") && state == "uploaded" && validUrl != null) {
                apkAssets += ApkAsset(name, validUrl, asset.optLong("size", 0L).coerceAtLeast(0L))
            }
        }

        val chosen = if (apkAssets.size == 1) {
            apkAssets.first()
        } else {
            apkAssets.firstOrNull { it.name.contains("universal", ignoreCase = true) }
        }

        val rawNotes = if (release.isNull("body")) "" else release.optString("body", "")
        val rawHtmlUrl = if (release.isNull("html_url")) null else release.optString("html_url", "")

        return AppUpdate(
            version = tagName.removePrefix("v").removePrefix("V"),
            currentVersion = currentVersion,
            notes = rawNotes.take(6000),
            releaseUrl = githubUrl(rawHtmlUrl) ?: RELEASES_URL,
            downloadUrl = chosen?.downloadUrl,
            assetName = chosen?.name ?: "",
            assetSizeBytes = chosen?.size ?: 0L
        )
    }

    @Suppress("DEPRECATION")
    fun installedVersion(context: Context): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.versionName?.takeIf { it.isNotBlank() } ?: "3.4.0"
        } catch (_: Exception) {
            "3.4.0"
        }
    }

    suspend fun checkForUpdate(context: Context): AppUpdate? = withContext(Dispatchers.IO) {
        val current = installedVersion(context)
        if (versionParts(current) == null) {
            throw IllegalStateException("无法识别当前应用版本：$current")
        }
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = API_TIMEOUT_MS
            readTimeout = API_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Focus-Android/$current")
        }
        try {
            val status = conn.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext null
            }
            if (status != HttpURLConnection.HTTP_OK) {
                throw IOException("检查更新失败 (HTTP $status)")
            }
            val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            parseReleaseJson(body, current)
        } finally {
            conn.disconnect()
        }
    }

    fun cachedApkFile(context: Context, update: AppUpdate): File? {
        val dir = File(context.cacheDir, "updates")
        val target = File(dir, sanitizeApkFileName(update.assetName, update.version))
        if (!target.isFile || target.length() <= 0L) return null
        if (update.assetSizeBytes > 0L && target.length() != update.assetSizeBytes) return null
        val header = ByteArray(4)
        val read = try {
            target.inputStream().use { it.read(header) }
        } catch (_: Exception) {
            0
        }
        return if (isValidApkHeader(header, read)) target else null
    }

    suspend fun downloadApk(
        context: Context,
        update: AppUpdate,
        onProgress: (DownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val directUrl = githubUrl(update.downloadUrl)
            ?: throw IllegalStateException("该版本暂未提供可下载的安装包")

        cachedApkFile(context, update)?.let { existing ->
            onProgress(DownloadProgress(existing.length(), existing.length(), "已缓存"))
            return@withContext existing
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile) file.delete()
        }

        val finalFile = File(updatesDir, sanitizeApkFileName(update.assetName, update.version))
        val partFile = File(updatesDir, "${finalFile.name}.part")

        val candidates = buildList {
            DOMESTIC_MIRRORS.forEach { mirror ->
                add(mirror.name to toMirrorUrl(directUrl, mirror.prefix))
            }
            add("GitHub 官方源" to directUrl)
        }

        var lastError: Exception? = null
        for ((label, candidateUrl) in candidates) {
            currentCoroutineContext().ensureActive()
            partFile.delete()
            try {
                downloadSingleAttempt(
                    startUrl = candidateUrl,
                    sourceLabel = label,
                    expectedSize = update.assetSizeBytes,
                    partFile = partFile,
                    onProgress = onProgress
                )
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                return@withContext finalFile
            } catch (e: kotlinx.coroutines.CancellationException) {
                partFile.delete()
                throw e
            } catch (e: Exception) {
                partFile.delete()
                lastError = e
            }
        }

        throw lastError ?: IOException("下载失败，请尝试浏览器下载")
    }

    private suspend fun downloadSingleAttempt(
        startUrl: String,
        sourceLabel: String,
        expectedSize: Long,
        partFile: File,
        onProgress: (DownloadProgress) -> Unit
    ) {
        var currentUrl = startUrl
        var redirects = 0
        var connection: HttpURLConnection? = null

        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val parsed = URI(currentUrl)
                if (!parsed.scheme.equals("https", ignoreCase = true)) {
                    throw IOException("拒绝非 HTTPS 下载链接")
                }

                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = DOWNLOAD_CONNECT_TIMEOUT_MS
                    readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                    useCaches = false
                    setRequestProperty("User-Agent", "Focus-Android")
                }
                connection = conn

                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("重定向缺少目标地址")
                    conn.disconnect()
                    connection = null
                    redirects++
                    if (redirects > MAX_REDIRECTS) throw IOException("重定向次数过多")
                    currentUrl = parsed.resolve(location).toASCIIString()
                    continue
                }

                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("$sourceLabel 返回 HTTP $code")
                }

                val contentLength = conn.contentLengthLong
                val totalBytes = when {
                    contentLength > 0L -> contentLength
                    expectedSize > 0L -> expectedSize
                    else -> -1L
                }

                onProgress(DownloadProgress(0L, totalBytes, sourceLabel))

                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                var checkedHeader = false
                var lastEmit = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (!checkedHeader) {
                                checkedHeader = true
                                if (!isValidApkHeader(buffer, read)) {
                                    throw IOException("$sourceLabel 返回的内容不是有效的 APK 文件")
                                }
                            }
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 80L) {
                                lastEmit = now
                                onProgress(DownloadProgress(downloaded, totalBytes, sourceLabel))
                            }
                        }
                        output.flush()
                    }
                }

                if (!checkedHeader || downloaded <= 0L) {
                    throw IOException("$sourceLabel 下载的文件为空")
                }
                if (contentLength > 0L && downloaded != contentLength) {
                    throw IOException("$sourceLabel 下载不完整 ($downloaded/$contentLength)")
                }

                onProgress(DownloadProgress(downloaded, totalBytes.coerceAtLeast(downloaded), sourceLabel))
                return
            }
        } finally {
            connection?.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun installApk(context: Context, apkFile: File): InstallOutcome {
        if (!apkFile.isFile || apkFile.length() <= 0L) return InstallOutcome.FAILED
        if (!canInstallPackages(context)) return InstallOutcome.NEED_PERMISSION
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallOutcome.LAUNCHED
        } catch (_: Exception) {
            InstallOutcome.FAILED
        }
    }

    fun openUrlInBrowser(context: Context, url: String): Boolean {
        val safeUrl = isAllowedUrl(url) ?: githubUrl(url) ?: return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) "%.1f MB".format(mb) else "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
