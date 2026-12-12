package cn.norlive.focus.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.norlive.focus.update.AppUpdate
import cn.norlive.focus.update.AppUpdater
import cn.norlive.focus.update.DownloadProgress
import cn.norlive.focus.update.InstallOutcome
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun UpdateDialog(
    update: AppUpdate,
    statusRefreshToken: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var downloadJob by remember(update.version) { mutableStateOf<Job?>(null) }
    var progress by remember(update.version) { mutableStateOf<DownloadProgress?>(null) }
    var downloadedFile by remember(update.version) {
        mutableStateOf(AppUpdater.cachedApkFile(context, update))
    }
    var waitingPermission by remember(update.version) { mutableStateOf(false) }
    var errorMessage by remember(update.version) { mutableStateOf<String?>(null) }

    val downloading = downloadJob?.isActive == true

    fun triggerInstall(file: File) {
        when (AppUpdater.installApk(context, file)) {
            InstallOutcome.LAUNCHED -> {
                waitingPermission = false
                errorMessage = null
            }
            InstallOutcome.NEED_PERMISSION -> {
                waitingPermission = true
                errorMessage = null
                Toast.makeText(context, "请先允许 Focus 安装更新包", Toast.LENGTH_LONG).show()
                if (!AppUpdater.openUnknownSourcesSettings(context)) {
                    errorMessage = "无法打开系统安装权限设置，请在系统设置中手动开启"
                }
            }
            InstallOutcome.FAILED -> {
                waitingPermission = false
                errorMessage = "无法拉起系统安装器，请尝试下方的浏览器下载"
            }
        }
    }

    LaunchedEffect(statusRefreshToken, waitingPermission, downloadedFile) {
        val file = downloadedFile ?: return@LaunchedEffect
        if (waitingPermission && AppUpdater.canInstallPackages(context)) {
            triggerInstall(file)
        }
    }

    DisposableEffect(update.version) {
        onDispose {
            downloadJob?.cancel()
        }
    }

    fun startDownload() {
        if (downloading) return
        errorMessage = null
        waitingPermission = false
        downloadJob = scope.launch {
            try {
                val apkFile = AppUpdater.downloadApk(context, update) { state ->
                    progress = state
                }
                downloadedFile = apkFile
                progress = null
                triggerInstall(apkFile)
            } catch (_: CancellationException) {
                progress = null
            } catch (e: Exception) {
                progress = null
                errorMessage = e.message?.takeIf { it.isNotBlank() } ?: "下载失败，请尝试浏览器下载"
            } finally {
                downloadJob = null
            }
        }
    }

    fun openExternal(url: String) {
        if (!AppUpdater.openUrlInBrowser(context, url)) {
            Toast.makeText(context, "无法打开浏览器", Toast.LENGTH_SHORT).show()
        }
    }

    Dialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !downloading,
            dismissOnClickOutside = !downloading
        )
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surface,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "发现新版本",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "v${update.currentVersion} → v${update.version}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (update.assetName.isNotEmpty()) {
                    val sizeText = AppUpdater.formatFileSize(update.assetSizeBytes)
                    val meta = if (sizeText.isNotEmpty()) "${update.assetName} · $sizeText" else update.assetName
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp, max = 180.dp)
                        .background(colors.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = update.notes.ifBlank { "包含体验优化与问题修复，支持直接覆盖安装，保留本地专注数据。" },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                        lineHeight = 19.sp
                    )
                }

                if (downloading) {
                    val currentProgress = progress
                    val fraction = currentProgress?.fraction
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    val statusText = buildString {
                        append("正在通过 ")
                        append(currentProgress?.sourceLabel ?: "镜像")
                        append(" 下载")
                        if (fraction != null) {
                            append(" ${(fraction * 100).toInt()}%")
                        }
                        if (currentProgress != null && currentProgress.downloadedBytes > 0L) {
                            append(" (")
                            append(AppUpdater.formatFileSize(currentProgress.downloadedBytes))
                            if (currentProgress.totalBytes > 0L) {
                                append(" / ")
                                append(AppUpdater.formatFileSize(currentProgress.totalBytes))
                            }
                            append(")")
                        }
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { downloadJob?.cancel() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("取消下载")
                    }
                } else {
                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error
                        )
                    }

                    val readyFile = downloadedFile
                    when {
                        readyFile != null && waitingPermission -> {
                            Text(
                                text = "安装包已就绪。请在系统设置中允许 Focus 安装未知应用，返回后将自动继续安装。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Button(
                                onClick = { AppUpdater.openUnknownSourcesSettings(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("前往开启安装权限")
                            }
                            FilledTonalButton(
                                onClick = { triggerInstall(readyFile) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("已开启权限，立即安装")
                            }
                        }

                        readyFile != null -> {
                            Button(
                                onClick = { triggerInstall(readyFile) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("立即覆盖安装")
                            }
                        }

                        update.downloadUrl != null -> {
                            Button(
                                onClick = { startDownload() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("直接下载并安装")
                            }
                        }

                        else -> {
                            Button(
                                onClick = { openExternal(update.releaseUrl) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("前往 GitHub 发布页")
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(top = 2.dp))

                    if (update.downloadUrl != null) {
                        Text(
                            text = "备用浏览器下载通道",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    openExternal(
                                        AppUpdater.toMirrorUrl(
                                            update.downloadUrl,
                                            AppUpdater.DOMESTIC_MIRRORS[0].prefix
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("极速镜像", fontSize = 12.sp, maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = {
                                    openExternal(
                                        AppUpdater.toMirrorUrl(
                                            update.downloadUrl,
                                            AppUpdater.DOMESTIC_MIRRORS[1].prefix
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("备用镜像", fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { openExternal(update.downloadUrl) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("GitHub 源", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { openExternal(update.releaseUrl) }) {
                            Text("查看发布页")
                        }
                        TextButton(onClick = onDismiss) {
                            Text("稍后再说")
                        }
                    }
                }
            }
        }
    }
}
