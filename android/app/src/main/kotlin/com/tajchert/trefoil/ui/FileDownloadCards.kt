package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.downloads.*
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import java.util.Locale

/** UI-origin identity accompanies every remote action; local completed-file actions work offline. */
data class FileDownloadUi(
    val environmentId: String? = null,
    val threadId: String? = null,
    val canDownload: Boolean = false,
    val downloads: Map<DownloadKey, FileDownloadState> = emptyMap(),
    val onDownload: (String, String, RemoteFileReference) -> Unit = { _, _, _ -> },
    val onCancel: (String, String, RemoteFileReference) -> Unit = { _, _, _ -> },
    val onOpen: (CompletedDownload) -> Unit = {},
    val onShare: (CompletedDownload) -> Unit = {},
    val onInstall: (CompletedDownload) -> Unit = {},
    val imageLoader: InlineImageLoader? = null,
    val htmlLoader: HtmlRenderLoader? = null,
)
internal val LocalFileDownloadUi = staticCompositionLocalOf { FileDownloadUi() }

@Composable
internal fun MessageFileCards(message: ConversationMessage, modifier: Modifier = Modifier, excludePaths: Set<String> = emptySet()) {
    val files = remember(message, excludePaths) {
        if (message.streaming) emptyList()
        else message.remoteFiles().filterNot { ref ->
            ref.attachmentId == null && ref.toolOutputItemId == null && ref.path != null && ref.path in excludePaths && ref.isInlineImage()
        }
    }
    if (files.isEmpty()) return
    Column(modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        files.forEach { reference -> key(reference.identity) { InlineOrCard(reference) } }
    }
}

@Composable
internal fun DownloadFileCard(reference: RemoteFileReference, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val key = ui.environmentId?.let { environmentId -> ui.threadId?.let { DownloadKey(environmentId, it, reference.identity) } }
    val state = ui.downloads[key]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val downloading = state?.status == DownloadStatus.Downloading
    val apk = reference.fileName.endsWith(".apk", ignoreCase = true) || reference.mimeType == DownloadFileActions.APK_MIME
    fun remoteAction(action: (String, String, RemoteFileReference) -> Unit) {
        val environment = ui.environmentId ?: return
        val thread = ui.threadId ?: return
        action(environment, thread, reference)
    }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Tf.colors.s1, contentColor = Tf.colors.text, border = BorderStroke(1.dp, Tf.colors.line)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (apk) Icon(Icons.Default.Android, null, Modifier.size(22.dp), tint = Tf.colors.muted) else Icon(TfIcons.File, null, Modifier.size(22.dp), tint = Tf.colors.muted)
                Column(Modifier.weight(1f)) {
                    Text(completed?.displayName ?: reference.fileName, style = TrefoilType.mono.copy(fontSize = 13.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val label = when {
                        completed != null -> tr(
                            "${fileByteLabel(completed.sizeBytes)} · Saved to Downloads/Trefoil",
                            "${fileByteLabel(completed.sizeBytes)} · 已保存到 Downloads/Trefoil",
                        )
                        downloading -> {
                            val downloaded = fileByteLabel(state.bytesDownloaded)
                            state.totalBytes?.let { "$downloaded / ${fileByteLabel(it)}" }
                                ?: tr("$downloaded downloaded", "已下载 $downloaded")
                        }
                        state?.status == DownloadStatus.Cancelled -> tr("Download cancelled", "下载已取消")
                        state?.status == DownloadStatus.Failed -> tr("Download failed", "下载失败")
                        else -> listOfNotNull(
                            if (apk) tr("Android package", "Android 安装包") else tr("File", "文件"),
                            reference.sizeBytes?.let(::fileByteLabel),
                        ).joinToString(" · ")
                    }
                    Text(label, Modifier.padding(top = 3.dp), style = TrefoilType.meta.copy(fontSize = 12.sp), color = Tf.colors.muted)
                }
                when {
                    downloading -> TfIconButton(Icons.Default.Close, tr("Cancel download ${reference.fileName}", "取消下载 ${reference.fileName}"), { remoteAction(ui.onCancel) })
                    completed != null -> TfIconButton(Icons.Default.Refresh, tr("Download fresh copy of ${reference.fileName}", "重新下载 ${reference.fileName}"), { remoteAction(ui.onDownload) }, enabled = ui.canDownload && key != null)
                    completed == null -> {
                        val retry = state?.status in setOf(DownloadStatus.Cancelled, DownloadStatus.Failed)
                        TfIconButton(
                            Icons.Default.Download,
                            if (retry) tr("Retry download ${reference.fileName}", "重试下载 ${reference.fileName}") else tr("Download ${reference.fileName}", "下载 ${reference.fileName}"),
                            { remoteAction(ui.onDownload) },
                            enabled = ui.canDownload && key != null,
                        )
                    }
                }
            }
            if (downloading) {
                val total = state.totalBytes
                if (total != null && total > 0) LinearProgressIndicator(progress = { (state.bytesDownloaded.toDouble() / total).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            if (state?.status in setOf(DownloadStatus.Failed, DownloadStatus.Cancelled)) Text(state?.error ?: tr("Tap Retry to try again.", "点击重试以重新下载。"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (completed != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { ui.onShare(completed) }) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Share", "分享")) }
                FilledTonalButton(onClick = { if (completed.isApk) ui.onInstall(completed) else ui.onOpen(completed) }) {
                    Icon(if (completed.isApk) Icons.Default.InstallMobile else Icons.Default.OpenInNew, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp)); Text(if (completed.isApk) tr("Install", "安装") else tr("Open", "打开"))
                }
            }
        }
    }
}

internal fun fileByteLabel(bytes: Long): String = when {
    bytes < 1024 -> "${bytes.coerceAtLeast(0)} B"
    bytes < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    bytes < 1024 * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
}
