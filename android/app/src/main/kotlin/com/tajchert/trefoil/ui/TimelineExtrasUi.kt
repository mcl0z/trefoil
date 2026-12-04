/* Structured timeline extra cards and live command output box (MIT).
 * Adapted from T3 Code timeline components. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.CompactionInfo
import com.tajchert.trefoil.core.model.ContextHandoffInfo
import com.tajchert.trefoil.core.model.LiveCommandOutput
import com.tajchert.trefoil.core.model.StructuredFailure
import com.tajchert.trefoil.core.model.ThreadJumpInfo
import com.tajchert.trefoil.core.model.TodoListItem
import com.tajchert.trefoil.core.model.TodoStep
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Active conversation thread id for leaf composables (e.g. live command output streaming). */
internal val LocalActiveThreadId = staticCompositionLocalOf<String?> { null }

/* ---------- 1. TodoListCard ---------- */

@Composable
internal fun TodoListCard(
    todoList: TodoListItem,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val steps = todoList.steps
    val explanation = todoList.explanation?.trim()?.takeIf { it.isNotEmpty() }
    val totalCount = steps.size
    val completedCount = steps.count { it.status == "completed" }
    val allDone = totalCount > 0 && completedCount == totalCount
    var expanded by rememberSaveable(todoList.planId) { mutableStateOf(true) }
    val toggleLabel = if (expanded) tr("Collapse plan steps", "折叠任务进度") else tr("Expand plan steps", "展开任务进度")
    val stateDesc = if (expanded) tr("Expanded", "已展开") else tr("Collapsed", "已折叠")
    val cardShape = RoundedCornerShape(14.dp)

    Surface(
        modifier = modifier.fillMaxWidth().testTag("todo-list-card:${todoList.planId}"),
        shape = cardShape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRing(cardShape)
                    .handPointer()
                    .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                    .semantics { stateDescription = stateDesc }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (allDone) TfIcons.Check else TfIcons.Settled,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (allDone) c.green else c.accent,
                )
                Text(
                    text = tr("Plan steps", "任务进度"),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (allDone) c.accentSoft else c.s2,
                    contentColor = if (allDone) c.green else c.muted,
                ) {
                    Text(
                        text = "$completedCount/$totalCount",
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Icon(
                    imageVector = if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                    contentDescription = toggleLabel,
                    modifier = Modifier.size(14.dp),
                    tint = c.muted,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = c.line)
                    if (explanation != null) {
                        Text(
                            text = explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        steps.forEach { step ->
                            TodoStepRow(step = step, animationsOff = animationsOff)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoStepRow(step: TodoStep, animationsOff: Boolean) {
    val c = Tf.colors
    val status = step.status
    val isCompleted = status == "completed"
    val isRunning = status == "running" || status == "in_progress" || status == "inProgress"
    val durationMs = step.durationMs

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier.padding(top = 2.dp).size(15.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isCompleted -> Icon(TfIcons.Check, null, Modifier.size(14.dp), tint = c.green)
                isRunning -> WorkingSpinner(size = 13.dp, color = c.accent, animated = !animationsOff)
                else -> {
                    val ringColor = c.muted.copy(alpha = 0.55f)
                    Canvas(Modifier.size(10.dp)) {
                        drawCircle(
                            color = ringColor,
                            radius = size.minDimension / 2f - 1.dp.toPx(),
                            style = Stroke(width = 1.4.dp.toPx()),
                        )
                    }
                }
            }
        }
        Text(
            text = step.text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (isRunning) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = when {
                isRunning -> c.text
                isCompleted -> c.muted
                else -> c.muted.copy(alpha = 0.82f)
            },
        )
        if (durationMs != null && durationMs > 0L && isCompleted) {
            Text(
                text = workDuration(durationMs),
                style = TrefoilType.mono.copy(fontSize = 11.sp),
                color = c.muted.copy(alpha = 0.75f),
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

/* ---------- 2. StructuredErrorCard ---------- */

private val resetClockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun formatResetCountdownText(resetInstant: Instant, nowMillis: Long): String {
    val localTime = resetClockFormatter.withZone(ZoneId.systemDefault()).format(resetInstant)
    val remainingMillis = Duration.between(Instant.ofEpochMilli(nowMillis), resetInstant).toMillis()
    if (remainingMillis <= 0L) {
        return "$localTime · ${l10n("Resetting shortly", "即将重置")}"
    }
    val totalMinutes = ((remainingMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val countdown = when {
        hours > 0L && minutes > 0L -> l10n("Resets in about ${hours}h ${minutes}m", "约 $hours 小时 $minutes 分后重置")
        hours > 0L -> l10n("Resets in about ${hours}h", "约 $hours 小时后重置")
        else -> l10n("Resets in about ${minutes}m", "约 $minutes 分钟后重置")
    }
    return "$localTime · $countdown"
}

private fun retryBadgeLabel(attempt: Int, maxAttempts: Int?): String =
    if (maxAttempts != null && maxAttempts > 0) l10n("Retry $attempt/$maxAttempts", "重试 $attempt/$maxAttempts")
    else l10n("Retry $attempt", "重试 $attempt")

private fun failureClassTitle(failureClass: String): String = when (failureClass) {
    "provider_error" -> l10n("Provider error", "模型服务错误")
    "transport_error" -> l10n("Connection error", "传输连接错误")
    "permission_error" -> l10n("Permission error", "权限不足")
    "validation_error" -> l10n("Request error", "请求参数错误")
    else -> l10n("Error", "发生错误")
}

@Composable
internal fun StructuredErrorCard(
    failure: StructuredFailure,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val uriHandler = LocalUriHandler.current
    val isUsageLimit = failure.failureClass == "usage_limit"
    val message = failure.message.trim()
    val code = failure.code?.trim()?.takeIf { it.isNotEmpty() }
    val resetAt = failure.resetAt?.trim()?.takeIf { it.isNotEmpty() }
    val verificationUrl = failure.verificationUrl?.trim()?.takeIf { it.isNotEmpty() }
    val retryAttempt = failure.retryAttempt
    val retryMax = failure.retryMaxAttempts

    if (isUsageLimit) {
        val resetInstant = remember(resetAt) {
            resetAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
        }
        var nowMillis by remember(resetAt) { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(resetInstant) {
            if (resetInstant == null) return@LaunchedEffect
            nowMillis = System.currentTimeMillis()
            while (true) {
                delay(30_000L)
                nowMillis = System.currentTimeMillis()
            }
        }
        Surface(
            modifier = modifier.fillMaxWidth().testTag("structured-error:usage_limit"),
            shape = RoundedCornerShape(14.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.amber.copy(alpha = 0.5f)),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SectionLabel(tr("Usage limit reached", "达到用量上限"), Modifier.weight(1f), dot = c.amber)
                    if (retryAttempt != null) {
                        MetaBadgePill(
                            text = retryBadgeLabel(retryAttempt, retryMax),
                            containerColor = c.amberSoft,
                            contentColor = c.amber,
                        )
                    }
                }
                if (message.isNotEmpty()) {
                    SelectionContainer {
                        Text(message, style = MaterialTheme.typography.bodySmall, color = c.text)
                    }
                }
                if (resetInstant != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = c.amberSoft.copy(alpha = if (c.isDark) 0.7f else 0.85f),
                        contentColor = c.amber,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(TfIcons.Gauge, null, Modifier.size(14.dp), tint = c.amber)
                            Text(
                                text = formatResetCountdownText(resetInstant, nowMillis),
                                style = TrefoilType.meta.copy(fontSize = 12.sp),
                                color = c.amber,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (verificationUrl != null) {
                    val btnShape = RoundedCornerShape(10.dp)
                    Surface(
                        onClick = { runCatching { uriHandler.openUri(verificationUrl) } },
                        shape = btnShape,
                        color = c.s2,
                        contentColor = c.text,
                        border = BorderStroke(1.dp, c.amber.copy(alpha = 0.45f)),
                        modifier = Modifier.focusRing(btnShape).handPointer().semantics { role = Role.Button },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(TfIcons.Link, null, Modifier.size(14.dp), tint = c.amber)
                            Text(
                                text = tr("Verify account", "打开验证页面"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.text,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth().testTag("structured-error:${failure.failureClass}"),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.red.copy(alpha = 0.35f)),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(c.red))
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(TfIcons.Alert, null, Modifier.size(14.dp), tint = c.red)
                    Text(
                        text = failureClassTitle(failure.failureClass),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = c.red,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (code != null) {
                        MetaBadgePill(
                            text = code,
                            containerColor = c.s2,
                            contentColor = c.muted,
                            mono = true,
                        )
                    }
                    if (retryAttempt != null) {
                        MetaBadgePill(
                            text = retryBadgeLabel(retryAttempt, retryMax),
                            containerColor = c.red.copy(alpha = 0.14f),
                            contentColor = c.red,
                        )
                    }
                }
                if (message.isNotEmpty()) {
                    SelectionContainer {
                        Text(message, style = MaterialTheme.typography.bodySmall, color = c.text)
                    }
                }
                if (verificationUrl != null) {
                    val btnShape = RoundedCornerShape(10.dp)
                    Surface(
                        onClick = { runCatching { uriHandler.openUri(verificationUrl) } },
                        shape = btnShape,
                        color = c.s2,
                        contentColor = c.text,
                        border = BorderStroke(1.dp, c.line),
                        modifier = Modifier.padding(top = 2.dp).focusRing(btnShape).handPointer().semantics { role = Role.Button },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(TfIcons.Link, null, Modifier.size(13.dp), tint = c.muted)
                            Text(
                                text = tr("Verify account", "打开验证页面"),
                                style = MaterialTheme.typography.labelMedium,
                                color = c.text,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaBadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    mono: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = if (mono) TrefoilType.mono.copy(fontSize = 11.sp) else MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/* ---------- 3. ForceStopInterruptRow ---------- */

@Composable
internal fun ForceStopInterruptRow(
    activity: ToolActivity,
    threadId: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val extras = LocalConversationExtras.current
    val scope = rememberCoroutineScope()
    val animationsOff = rememberAnimationsOff()
    val unresponsiveAt = activity.unresponsiveAt?.takeIf { it.isNotBlank() }
    val runId = activity.runId
    val detail = activity.detail.trim()
    val isUnresponsive = unresponsiveAt != null
    val isRunning = activity.isRunning

    var submitting by remember(activity.id) { mutableStateOf(false) }
    var feedbackMessage by remember(activity.id) { mutableStateOf<String?>(null) }
    var feedbackError by remember(activity.id) { mutableStateOf<String?>(null) }

    val forceStopHandler = extras.onForceStopThread
    val canForceStop = isUnresponsive && threadId != null && forceStopHandler != null && enabled && !submitting
    val fallbackSuccess = tr("Force stop requested.", "已发送强制停止指令。")
    val fallbackFailure = tr("Force stop failed. Try again.", "强制停止失败，请重试。")

    Surface(
        modifier = modifier.fillMaxWidth().testTag("force-stop-interrupt:${activity.id}"),
        shape = RoundedCornerShape(14.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, if (isUnresponsive) c.red.copy(alpha = 0.45f) else c.line),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    isUnresponsive -> Icon(TfIcons.Alert, null, Modifier.size(16.dp), tint = c.red)
                    isRunning -> WorkingSpinner(size = 15.dp, color = c.amber, animated = !animationsOff)
                    else -> Icon(TfIcons.Stop, null, Modifier.size(15.dp), tint = c.muted)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = when {
                            isUnresponsive -> tr("Stop request timed out", "停止请求未响应")
                            isRunning -> tr("Stopping run…", "正在请求停止…")
                            else -> tr("Stop requested", "已请求停止")
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = if (isUnresponsive) c.red else c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = when {
                        isUnresponsive -> tr(
                            "The agent did not stop in time. Force stop will terminate the active run.",
                            "代理未能及时响应停止，可强制终止当前运行。",
                        )
                        detail.isNotEmpty() -> detail
                        else -> null
                    }
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                }
                if (isUnresponsive && threadId != null) {
                    val btnShape = RoundedCornerShape(18.dp)
                    Surface(
                        onClick = {
                            val handler = forceStopHandler ?: return@Surface
                            if (submitting || !enabled) return@Surface
                            submitting = true
                            feedbackMessage = null
                            feedbackError = null
                            scope.launch {
                                val res = handler(threadId, runId)
                                submitting = false
                                res.onSuccess { msg ->
                                    feedbackMessage = msg.trim().takeIf { it.isNotEmpty() } ?: fallbackSuccess
                                }.onFailure { err ->
                                    feedbackError = err.message?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackFailure
                                }
                            }
                        },
                        enabled = canForceStop,
                        shape = btnShape,
                        color = c.red,
                        contentColor = c.bg,
                        modifier = Modifier
                            .alpha(if (canForceStop || submitting) 1f else 0.45f)
                            .focusRing(btnShape)
                            .handPointer(canForceStop)
                            .testTag("force-stop-button:${activity.id}")
                            .semantics { role = Role.Button },
                    ) {
                        Row(
                            modifier = Modifier.height(34.dp).padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (submitting) {
                                WorkingSpinner(size = 13.dp, color = c.bg, animated = !animationsOff)
                            } else {
                                Icon(TfIcons.Stop, null, Modifier.size(13.dp), tint = c.bg)
                            }
                            Text(
                                text = if (submitting) tr("Stopping…", "停止中…") else tr("Force stop", "强制停止"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.bg,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            feedbackMessage?.let { msg ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(TfIcons.Check, null, Modifier.size(13.dp), tint = c.green)
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = c.green)
                }
            }
            feedbackError?.let { err ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(TfIcons.Alert, null, Modifier.size(13.dp), tint = c.red)
                    Text(err, style = MaterialTheme.typography.bodySmall, color = c.red)
                }
            }
        }
    }
}

/* ---------- 4. ContextDividerRow (Compaction & Handoff) ---------- */

internal fun formatCompactTokens(count: Int): String = when {
    count >= 1_000_000 -> {
        val m = count / 100_000
        if (m % 10 == 0) "${m / 10}M" else "${m / 10}.${m % 10}M"
    }
    count >= 10_000 -> "${(count + 500) / 1000}k"
    count >= 1_000 -> {
        val k = count / 100
        if (k % 10 == 0) "${k / 10}k" else "${k / 10}.${k % 10}k"
    }
    else -> count.toString()
}

@Composable
internal fun ContextDividerRow(
    compaction: CompactionInfo,
    modifier: Modifier = Modifier,
) {
    val before = compaction.beforeTokenCount
    val after = compaction.afterTokenCount
    val summary = compaction.summary?.trim()?.takeIf { it.isNotEmpty() }
    val tokenSuffix = when {
        before != null && after != null -> " · ${formatCompactTokens(before)} → ${formatCompactTokens(after)} tokens"
        after != null -> " · → ${formatCompactTokens(after)} tokens"
        before != null -> " · ${formatCompactTokens(before)} tokens"
        else -> ""
    }
    ContextDividerPill(
        icon = TfIcons.Bolt,
        label = tr("Context compacted", "上下文已压缩") + tokenSuffix,
        summary = summary,
        tag = "context-compaction-divider",
        modifier = modifier,
    )
}

@Composable
internal fun ContextDividerRow(
    handoff: ContextHandoffInfo,
    modifier: Modifier = Modifier,
) {
    val toModel = handoff.toModel?.trim()?.takeIf { it.isNotEmpty() }
    val summary = handoff.summary?.trim()?.takeIf { it.isNotEmpty() }
    val label = if (toModel != null) {
        tr("Handed off to $toModel", "上下文已交接至 $toModel")
    } else {
        tr("Context handed off", "上下文已交接")
    }
    ContextDividerPill(
        icon = TfIcons.Sparkle,
        label = label,
        summary = summary,
        tag = "context-handoff-divider",
        modifier = modifier,
    )
}

@Composable
private fun ContextDividerPill(
    icon: ImageVector,
    label: String,
    summary: String?,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    var expanded by rememberSaveable(tag, label, summary) { mutableStateOf(false) }
    val hasSummary = summary != null
    val pillShape = RoundedCornerShape(999.dp)
    val toggleLabel = if (expanded) tr("Hide summary", "收起摘要") else tr("Show summary", "查看摘要")

    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HorizontalDivider(Modifier.weight(1f), color = c.line)
            Surface(
                shape = pillShape,
                color = c.s1,
                contentColor = c.muted,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .then(
                        if (hasSummary) {
                            Modifier
                                .focusRing(pillShape)
                                .handPointer()
                                .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
                        } else Modifier,
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(icon, null, Modifier.size(13.dp), tint = c.muted)
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f, fill = false),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasSummary) {
                        Icon(
                            imageVector = if (expanded) TfIcons.ChevronDown else TfIcons.ChevronRight,
                            contentDescription = toggleLabel,
                            modifier = Modifier.size(12.dp),
                            tint = c.muted,
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.weight(1f), color = c.line)
        }
        AnimatedVisibility(visible = expanded && summary != null) {
            if (summary != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.s1,
                    contentColor = c.text,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/* ---------- 5. ThreadJumpCardRow ---------- */

@Composable
internal fun ThreadJumpCardRow(
    jump: ThreadJumpInfo,
    onOpenThread: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val targetThreadId = jump.targetThreadId
    val targetModel = jump.targetModel?.trim()?.takeIf { it.isNotEmpty() }
    val isFork = jump.isFork
    val clickable = onOpenThread != null
    val cardShape = RoundedCornerShape(14.dp)
    val title = if (isFork) tr("Forked thread", "已派生分支对话") else tr("Thread created", "已创建子对话")
    val openLabel = tr("Open", "打开")

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (clickable) {
                    Modifier
                        .focusRing(cardShape)
                        .handPointer()
                        .clickable(role = Role.Button, onClickLabel = openLabel) { onOpenThread?.invoke(targetThreadId) }
                } else Modifier,
            )
            .testTag("thread-jump:$targetThreadId"),
        shape = cardShape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(30.dp).background(c.s2, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isFork) TfIcons.Branch else TfIcons.Threads,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = c.accent,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (targetModel != null) {
                    Text(
                        text = targetModel,
                        style = TrefoilType.mono.copy(fontSize = 11.sp),
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (clickable) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = openLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                        maxLines = 1,
                    )
                    Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.accent)
                }
            }
        }
    }
}

/* ---------- 6. Live command output streaming & ANSI stripping ---------- */

private val ansiOscRegex = Regex("""\u001B\][^\u0007\u001B]*(?:\u0007|\u001B\\)""")
private val ansiCsiRegex = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")
private val ansiEscRegex = Regex("""\u001B(?:\([0-9A-Za-z]|[@-Z\\-_])""")

/** Strips ANSI CSI/OSC escape sequences and applies carriage-return line overwrites. */
internal fun stripAnsiEscapes(text: String): String {
    if (text.isEmpty()) return ""
    val withoutEscapes = text
        .replace(ansiOscRegex, "")
        .replace(ansiCsiRegex, "")
        .replace(ansiEscRegex, "")
        .replace("\r\n", "\n")
    if ('\r' !in withoutEscapes) return withoutEscapes
    return withoutEscapes
        .split('\n')
        .joinToString("\n") { line ->
            if ('\r' !in line) line
            else line.split('\r').lastOrNull { it.isNotEmpty() }.orEmpty()
        }
}

@Composable
internal fun LiveCommandOutputBox(
    threadId: String,
    itemId: String,
    fallbackOutput: String?,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val observer = LocalConversationExtras.current.observeCommandOutput ?: return
    val animationsOff = rememberAnimationsOff()
    var liveState by remember(threadId, itemId) { mutableStateOf<LiveCommandOutput?>(null) }

    LaunchedEffect(threadId, itemId, observer) {
        observer(threadId, itemId).collect { snapshot ->
            liveState = snapshot
        }
    }

    val rawText = liveState?.text?.takeIf { it.isNotEmpty() } ?: fallbackOutput.orEmpty()
    val cleanedText = remember(rawText) { stripAnsiEscapes(rawText) }
    val isRunning = liveState?.running ?: true
    val truncated = liveState?.truncated == true
    val scrollState = rememberScrollState()

    LaunchedEffect(cleanedText) {
        if (cleanedText.isNotEmpty()) {
            scrollState.scrollTo(scrollState.maxValue)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("live-command-output:$itemId"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isRunning) {
                LiveStatusShimmerRow(
                    snapshot = LiveStatusSnapshot(label = tr("Live output…", "实时输出中…")),
                    modifier = Modifier.weight(1f, fill = false),
                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                    baseColor = c.green,
                    leading = { StatusDot(color = c.green, size = 7.dp) },
                )
            } else {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(TfIcons.Terminal, null, Modifier.size(13.dp), tint = c.muted)
                    Text(
                        text = tr("Command output", "命令输出"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                    )
                }
            }
            if (truncated) {
                MetaBadgePill(
                    text = tr("Truncated", "已截断"),
                    containerColor = c.amberSoft,
                    contentColor = c.amber,
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp, max = 220.dp)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (cleanedText.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isRunning) {
                            WorkingSpinner(size = 12.dp, color = c.muted, animated = !animationsOff)
                        }
                        Text(
                            text = tr("Waiting for output…", "等待输出…"),
                            style = TrefoilType.code.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = c.muted,
                        )
                    }
                } else {
                    SelectionContainer {
                        Text(
                            text = cleanedText,
                            style = TrefoilType.code.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = c.text,
                        )
                    }
                }
            }
        }
    }
}
