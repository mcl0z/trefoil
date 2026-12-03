package com.tajchert.trefoil.ui

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A locally picked document waiting to be uploaded and attached when the user sends. `toString()` is redacted. */
data class PendingComposerAttachment(
    val localId: String,
    val uriString: String,
    val spec: AttachmentUploadSpec,
) {
    override fun toString() = "PendingComposerAttachment(id=$localId, kind=${spec.kind}, sizeBytes=${spec.sizeBytes})"
}

/** Structured upload progress for pending composer attachments. */
@Immutable
data class AttachmentUploadProgress(
    val activeLocalId: String,
    val fileName: String,
    val isImage: Boolean,
    val currentIndex: Int,
    val totalCount: Int,
    val bytesUploaded: Long,
    val totalBytes: Long,
    val completedIds: Set<String> = emptySet(),
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesUploaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val percent: Int
        get() = (fraction * 100f).toInt().coerceIn(0, 100)
    val isFinalizing: Boolean
        get() = totalBytes > 0L && bytesUploaded >= totalBytes
}

/** Composer-facing attachment state and callbacks, scoped to the currently visible thread or draft. */
data class ComposerAttachmentUi(
    val pendingForKey: (String) -> List<PendingComposerAttachment> = { emptyList() },
    val uploading: Boolean = false,
    val uploadProgress: AttachmentUploadProgress? = null,
    val error: String? = null,
    val onAddUris: (String, List<Uri>) -> Unit = { _, _ -> },
    val onRemove: (String, String) -> Unit = { _, _ -> },
    val onClearError: () -> Unit = {},
)

/** Reads display name, MIME type and exact byte size from [resolver] and validates against T3's upload limits. */
internal fun readDocumentAttachment(resolver: ContentResolver, uri: Uri): Result<PendingComposerAttachment> {
    var displayName: String? = null
    var reportedSize: Long? = null
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) displayName = cursor.getString(nameIndex)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) reportedSize = cursor.getLong(sizeIndex)
            }
        }
    }
    val rawName = displayName?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
    val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
    val sizeBytes = reportedSize?.takeIf { it > 0L } ?: run {
        val measured = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                val maxProbe = MAX_FILE_ATTACHMENT_BYTES + 1L
                while (total < maxProbe) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    total += read
                }
                total
            }
        }.getOrNull() ?: run {
            val safeName = sanitizeAttachmentFileName(rawName)
            return Result.failure(IllegalStateException(l10n("Could not read $safeName.", "无法读取 $safeName。")))
        }
        measured
    }
    return validateAttachmentUploadSpec(rawName, mimeType, sizeBytes).map { spec ->
        PendingComposerAttachment(UUID.randomUUID().toString(), uri.toString(), spec)
    }
}

internal fun formatAttachmentSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${(bytes + 512L) / 1024L} KB"
    else -> "$bytes B"
}

/** Compact single-line upload progress bar perched cleanly above the composer. */
@Composable
internal fun AttachmentUploadProgressBar(
    progress: AttachmentUploadProgress,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    val animatedFraction by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0.03f, 1f),
        animationSpec = tween(durationMillis = 160),
        label = "attachment-upload-fraction",
    )
    val label = when {
        progress.isFinalizing && progress.totalCount > 1 ->
            tr("Processing ${progress.currentIndex}/${progress.totalCount}…", "正在处理 ${progress.currentIndex}/${progress.totalCount}…")
        progress.isFinalizing ->
            if (progress.isImage) tr("Processing image…", "正在处理图片…")
            else tr("Processing file…", "正在处理文件…")
        progress.totalCount > 1 ->
            tr("Uploading ${progress.currentIndex}/${progress.totalCount} · ${progress.fileName}", "正在上传 ${progress.currentIndex}/${progress.totalCount} · ${progress.fileName}")
        progress.totalBytes > 0L -> {
            val base = if (progress.isImage) tr("Uploading image", "正在上传图片") else tr("Uploading file", "正在上传文件")
            "$base · ${formatAttachmentSize(progress.bytesUploaded)} / ${formatAttachmentSize(progress.totalBytes)}"
        }
        else ->
            if (progress.isImage) tr("Uploading image…", "正在上传图片…")
            else tr("Uploading file…", "正在上传文件…")
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.s1)
            .border(BorderStroke(1.dp, c.line), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WorkingSpinner(size = 13.dp)
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = TrefoilType.meta.copy(fontSize = 12.sp, color = c.text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${progress.percent}%",
                style = TrefoilType.mono.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                    color = c.blue,
                ),
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(c.line),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFraction)
                    .clip(RoundedCornerShape(999.dp))
                    .background(c.blue),
            )
        }
    }
}

@Composable
private fun rememberLocalImageThumbnail(uriString: String, isImage: Boolean): ImageBitmap? {
    if (!isImage) return null
    val context = LocalContext.current
    var bitmap by remember(uriString) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uriString) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 96) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bitmap
}

@Composable
internal fun PendingAttachmentChips(
    attachments: List<PendingComposerAttachment>,
    enabled: Boolean,
    onRemove: (String) -> Unit,
    uploadProgress: AttachmentUploadProgress? = null,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 10.dp)
            .testTag("pending-attachment-strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attachments.forEach { item ->
            val isActive = uploadProgress?.activeLocalId == item.localId
            val isCompleted = uploadProgress != null && item.localId in uploadProgress.completedIds
            val isQueued = uploadProgress != null && !isActive && !isCompleted
            val isImage = item.spec.kind == OutgoingAttachmentKind.Image
            val thumb = rememberLocalImageThumbnail(item.uriString, isImage)
            val activeFraction by animateFloatAsState(
                targetValue = if (isActive) uploadProgress!!.fraction.coerceIn(0.03f, 1f) else 0f,
                animationSpec = tween(durationMillis = 160),
                label = "chip-upload-fraction",
            )
            val borderColor = when {
                isActive -> c.blue.copy(alpha = 0.55f)
                isCompleted -> c.green.copy(alpha = 0.45f)
                else -> c.line
            }
            val subtitle = when {
                isActive && uploadProgress!!.isFinalizing -> tr("Processing…", "处理中…")
                isActive -> tr("Uploading ${uploadProgress!!.percent}%", "上传中 ${uploadProgress.percent}%")
                isCompleted -> tr("Uploaded", "已上传")
                isQueued -> tr("Queued", "等待上传")
                else -> formatAttachmentSize(item.spec.sizeBytes)
            }
            val subtitleColor = when {
                isActive -> c.blue
                isCompleted -> c.green
                else -> c.muted
            }
            Column(
                Modifier
                    .width(IntrinsicSize.Max)
                    .widthIn(min = 108.dp, max = 228.dp)
                    .clip(shape)
                    .background(c.s2)
                    .border(BorderStroke(1.dp, borderColor), shape)
                    .testTag("pending-attachment-chip"),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .padding(start = if (thumb != null) 6.dp else 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb,
                            contentDescription = item.spec.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(BorderStroke(0.5.dp, c.line), RoundedCornerShape(8.dp)),
                        )
                    } else {
                        Icon(TfIcons.File, null, Modifier.size(16.dp), tint = c.muted)
                    }
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(item.spec.name, style = TrefoilType.meta, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            subtitle,
                            style = TrefoilType.mono.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                            color = subtitleColor,
                            maxLines = 1,
                        )
                    }
                    when {
                        isActive -> Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { WorkingSpinner(size = 13.dp) }
                        isCompleted -> Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            Icon(TfIcons.Check, tr("Uploaded", "已上传"), Modifier.size(14.dp), tint = c.green)
                        }
                        else -> TfIconButton(
                            TfIcons.Close,
                            tr("Remove ${item.spec.name}", "移除 ${item.spec.name}"),
                            { onRemove(item.localId) },
                            Modifier.size(30.dp),
                            enabled = enabled,
                            iconSize = 14.dp,
                            tint = c.muted,
                        )
                    }
                }
                if (isActive) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(c.line.copy(alpha = 0.5f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(activeFraction)
                                .background(c.blue),
                        )
                    }
                }
            }
        }
    }
}
