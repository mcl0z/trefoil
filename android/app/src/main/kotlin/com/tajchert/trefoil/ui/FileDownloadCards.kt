package com.tajchert.trefoil.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.downloads.*
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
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

private const val COMPACT_GROUP_PREVIEW_LIMIT = 6
private const val COMPACT_HEADER_PREVIEW_NAMES = 2

internal data class FileCardPartition(
    val inlineFiles: List<RemoteFileReference>,
    val standaloneFiles: List<RemoteFileReference>,
    val groupedFiles: List<RemoteFileReference>,
)

internal fun RemoteFileReference.isApkFile(): Boolean =
    fileName.endsWith(".apk", ignoreCase = true) || mimeType == DownloadFileActions.APK_MIME

internal fun RemoteFileReference.isPriorityDeliverable(): Boolean =
    attachmentId != null || toolOutputItemId != null || isApkFile()

internal fun partitionMessageFiles(files: List<RemoteFileReference>): FileCardPartition {
    val inlineFiles = files.filter { it.isInlineImage() }
    val downloadFiles = files.filterNot { it.isInlineImage() }
    if (downloadFiles.size <= 2) {
        return FileCardPartition(inlineFiles = inlineFiles, standaloneFiles = downloadFiles, groupedFiles = emptyList())
    }
    val priority = downloadFiles.filter { it.isPriorityDeliverable() }
    val regular = downloadFiles.filterNot { it.isPriorityDeliverable() }
    return when {
        priority.size <= 2 && regular.size >= 2 -> FileCardPartition(inlineFiles, priority, regular)
        priority.size <= 2 -> FileCardPartition(inlineFiles, downloadFiles, emptyList())
        else -> FileCardPartition(inlineFiles, emptyList(), downloadFiles)
    }
}

internal fun compactFilePreviewText(files: List<RemoteFileReference>, maxNames: Int = COMPACT_HEADER_PREVIEW_NAMES): String {
    val head = files.take(maxNames).joinToString(" · ") { it.fileName }
    val overflow = (files.size - maxNames).coerceAtLeast(0)
    return if (overflow > 0) "$head +$overflow" else head
}

private fun FileDownloadUi.keyFor(reference: RemoteFileReference): DownloadKey? =
    environmentId?.let { e -> threadId?.let { DownloadKey(e, it, reference.identity) } }

private fun FileDownloadUi.dispatch(reference: RemoteFileReference, action: (String, String, RemoteFileReference) -> Unit) {
    val environment = environmentId ?: return
    val thread = threadId ?: return
    action(environment, thread, reference)
}

@Composable
private fun downloadingProgressLabel(state: FileDownloadState): String {
    val downloaded = fileByteLabel(state.bytesDownloaded)
    return state.totalBytes?.let { "$downloaded / ${fileByteLabel(it)}" }
        ?: tr("$downloaded downloaded", "已下载 $downloaded")
}

@Composable
internal fun MessageFileCards(message: ConversationMessage, modifier: Modifier = Modifier, excludePaths: Set<String> = emptySet()) {
    val files = remember(message, excludePaths) {
        if (message.streaming) emptyList()
        else message.remoteFiles().filterNot { ref ->
            ref.attachmentId == null && ref.toolOutputItemId == null && ref.path != null && ref.path in excludePaths && ref.isInlineImage()
        }
    }
    if (files.isEmpty()) return
    val partition = remember(files) { partitionMessageFiles(files) }
    val alignEnd = message.role == "user"
    Column(
        modifier.padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        if (partition.groupedFiles.isEmpty()) {
            files.forEach { reference -> key(reference.identity) { InlineOrCard(reference) } }
        } else {
            partition.inlineFiles.forEach { reference -> key(reference.identity) { InlineOrCard(reference) } }
            partition.standaloneFiles.forEach { reference -> key(reference.identity) { DownloadFileCard(reference) } }
            CompactFileGroupCard(partition.groupedFiles)
        }
    }
}

@Composable
internal fun CompactFileGroupCard(files: List<RemoteFileReference>, modifier: Modifier = Modifier) {
    if (files.isEmpty()) return
    val ui = LocalFileDownloadUi.current
    val groupKey = remember(files) { files.joinToString("\u0000") { it.identity } }
    var expanded by rememberSaveable(groupKey) { mutableStateOf(false) }
    var showAll by rememberSaveable(groupKey) { mutableStateOf(false) }

    val downloadingCount = files.count { ui.downloads[ui.keyFor(it)]?.status == DownloadStatus.Downloading }
    val savedCount = files.count { ui.downloads[ui.keyFor(it)]?.status == DownloadStatus.Complete }
    val baseTitle = tr("${files.size} files", "${files.size} 个文件")
    val statusParts = buildList {
        if (downloadingCount > 0) add(tr("$downloadingCount downloading", "$downloadingCount 个下载中"))
        if (savedCount > 0) add(tr("$savedCount saved", "$savedCount 个已保存"))
    }
    val title = if (statusParts.isEmpty()) baseTitle else "$baseTitle · ${statusParts.joinToString(" · ")}"
    val shape = RoundedCornerShape(14.dp)

    Surface(
        modifier.fillMaxWidth(),
        shape = shape,
        color = Tf.colors.s1,
        contentColor = Tf.colors.text,
        border = BorderStroke(1.dp, Tf.colors.line),
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .testTag("file-group-toggle")
                    .focusRing(shape)
                    .handPointer()
                    .clickable(onClickLabel = if (expanded) tr("Collapse files", "折叠文件列表") else tr("Expand files", "展开文件列表")) {
                        expanded = !expanded
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(TfIcons.File, null, Modifier.size(18.dp), tint = Tf.colors.muted)
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = TrefoilType.meta.copy(fontSize = 13.sp, color = Tf.colors.text),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!expanded) {
                        Text(
                            compactFilePreviewText(files),
                            Modifier.padding(top = 2.dp),
                            style = TrefoilType.mono.copy(fontSize = 11.5.sp),
                            color = Tf.colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                    null,
                    Modifier.size(16.dp),
                    tint = Tf.colors.muted,
                )
            }
            if (expanded) {
                HorizontalDivider(color = Tf.colors.line)
                val visibleFiles = if (showAll || files.size <= COMPACT_GROUP_PREVIEW_LIMIT) {
                    files
                } else {
                    files.take(COMPACT_GROUP_PREVIEW_LIMIT)
                }
                visibleFiles.forEachIndexed { index, reference ->
                    if (index > 0) HorizontalDivider(color = Tf.colors.line.copy(alpha = 0.6f))
                    key(reference.identity) { CompactFileRow(reference) }
                }
                if (!showAll && files.size > COMPACT_GROUP_PREVIEW_LIMIT) {
                    HorizontalDivider(color = Tf.colors.line.copy(alpha = 0.6f))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .testTag("file-group-show-all")
                            .handPointer()
                            .clickable { showAll = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            tr("Show all ${files.size} files", "显示全部 ${files.size} 个文件"),
                            style = TrefoilType.meta.copy(fontSize = 12.sp),
                            color = Tf.colors.accent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactFileRow(reference: RemoteFileReference, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val key = ui.keyFor(reference)
    val state = ui.downloads[key]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val downloading = state?.status == DownloadStatus.Downloading
    val failedOrCancelled = state?.status in setOf(DownloadStatus.Failed, DownloadStatus.Cancelled)
    val apk = reference.isApkFile()

    val subtitle = when {
        completed != null -> tr("${fileByteLabel(completed.sizeBytes)} · Saved", "${fileByteLabel(completed.sizeBytes)} · 已保存")
        downloading -> downloadingProgressLabel(state)
        state?.status == DownloadStatus.Failed -> state.error ?: tr("Download failed", "下载失败")
        state?.status == DownloadStatus.Cancelled -> state.error ?: tr("Download cancelled", "下载已取消")
        apk -> listOfNotNull(tr("Android package", "Android 安装包"), reference.sizeBytes?.let(::fileByteLabel)).joinToString(" · ")
        reference.sizeBytes != null -> fileByteLabel(reference.sizeBytes!!)
        else -> null
    }

    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            if (apk) Icons.Default.Android else TfIcons.File,
            null,
            Modifier.size(18.dp),
            tint = Tf.colors.muted,
        )
        Column(Modifier.weight(1f)) {
            Text(
                completed?.displayName ?: reference.fileName,
                style = TrefoilType.mono.copy(fontSize = 12.5.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    Modifier.padding(top = 2.dp),
                    style = TrefoilType.meta.copy(fontSize = 11.5.sp),
                    color = if (failedOrCancelled) MaterialTheme.colorScheme.error else Tf.colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (downloading) {
                val total = state.totalBytes
                if (total != null && total > 0) {
                    LinearProgressIndicator(
                        progress = { (state.bytesDownloaded.toDouble() / total).coerceIn(0.0, 1.0).toFloat() },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp))
                }
            }
        }
        when {
            downloading -> TfIconButton(
                Icons.Default.Close,
                tr("Cancel download ${reference.fileName}", "取消下载 ${reference.fileName}"),
                { ui.dispatch(reference, ui.onCancel) },
                modifier = Modifier.size(34.dp),
                iconSize = 17.dp,
            )
            completed != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                TfIconButton(
                    Icons.Default.Share,
                    tr("Share ${reference.fileName}", "分享 ${reference.fileName}"),
                    { ui.onShare(completed) },
                    modifier = Modifier.size(34.dp),
                    iconSize = 17.dp,
                )
                TfIconButton(
                    if (completed.isApk) Icons.Default.InstallMobile else Icons.Default.OpenInNew,
                    if (completed.isApk) tr("Install ${reference.fileName}", "安装 ${reference.fileName}") else tr("Open ${reference.fileName}", "打开 ${reference.fileName}"),
                    { if (completed.isApk) ui.onInstall(completed) else ui.onOpen(completed) },
                    modifier = Modifier.size(34.dp),
                    iconSize = 17.dp,
                    tint = Tf.colors.accent,
                )
            }
            else -> {
                val retry = state?.status in setOf(DownloadStatus.Cancelled, DownloadStatus.Failed)
                TfIconButton(
                    Icons.Default.Download,
                    if (retry) tr("Retry download ${reference.fileName}", "重试下载 ${reference.fileName}") else tr("Download ${reference.fileName}", "下载 ${reference.fileName}"),
                    { ui.dispatch(reference, ui.onDownload) },
                    modifier = Modifier.size(34.dp),
                    iconSize = 17.dp,
                    enabled = ui.canDownload && key != null,
                )
            }
        }
    }
}

@Composable
internal fun DownloadFileCard(reference: RemoteFileReference, modifier: Modifier = Modifier) {
    val ui = LocalFileDownloadUi.current
    val key = ui.keyFor(reference)
    val state = ui.downloads[key]
    val completed = state?.completed?.takeIf { state.status == DownloadStatus.Complete }
    val downloading = state?.status == DownloadStatus.Downloading
    val apk = reference.isApkFile()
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
                        downloading -> downloadingProgressLabel(state)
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
                    downloading -> TfIconButton(Icons.Default.Close, tr("Cancel download ${reference.fileName}", "取消下载 ${reference.fileName}"), { ui.dispatch(reference, ui.onCancel) })
                    completed != null -> TfIconButton(Icons.Default.Refresh, tr("Download fresh copy of ${reference.fileName}", "重新下载 ${reference.fileName}"), { ui.dispatch(reference, ui.onDownload) }, enabled = ui.canDownload && key != null)
                    completed == null -> {
                        val retry = state?.status in setOf(DownloadStatus.Cancelled, DownloadStatus.Failed)
                        TfIconButton(
                            Icons.Default.Download,
                            if (retry) tr("Retry download ${reference.fileName}", "重试下载 ${reference.fileName}") else tr("Download ${reference.fileName}", "下载 ${reference.fileName}"),
                            { ui.dispatch(reference, ui.onDownload) },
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
