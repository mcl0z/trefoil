/* Live turn rows adapted from T3 Code web TimelineWorkGroupRows.tsx (WorkingTimelineRow, ThinkingTimelineRow),
 * V2LifecycleRow.tsx (SubagentTimelineLink, SubagentAvatar) and mobile floating-working-control.tsx (background status) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.ProviderInstance
import com.tajchert.trefoil.core.model.Subagent
import com.tajchert.trefoil.core.model.ToolActivity
import com.tajchert.trefoil.ui.adaptive.handPointer
import com.tajchert.trefoil.ui.adaptive.focusRing

/**
 * "Working for 1m 11s" at the top of the active turn: the same quiet row and divider as the "Worked for" fold it becomes
 * once the turn settles, ticking each second. Without a start time it reads "Working…".
 */
@Composable
internal fun WorkingTurnHeader(startedAt: Long?) {
    val c = Tf.colors
    val now = rememberThreadWorkClock(startedAt != null)
    val enLabel = if (startedAt != null) "Working for ${workingTimerLabel(now - startedAt)}" else "Working…"
    val label = if (startedAt != null) {
        tr(enLabel, "处理中 ${workingTimerLabel(now - startedAt)}")
    } else {
        tr(enLabel, "处理中…")
    }
    Column(Modifier.fillMaxWidth().testTag("working-header")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            ShimmerWipeText(
                text = label,
                style = WorkRowText.copy(fontFeatureSettings = "tnum"),
                baseColor = c.muted,
                highlightColor = c.text.copy(alpha = 0.85f),
                transitionKey = workingHeaderTransitionKey(enLabel),
            )
        }
        HorizontalDivider(color = c.line)
    }
}

/**
 * Trailing live indicator: icon + liquid-shimmer status text that wipes left-to-right with the shimmer
 * beam whenever the active phase changes.
 */
@Composable
internal fun ThinkingRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector = TfIcons.Reasoning,
    accent: Boolean = false,
) {
    val c = Tf.colors
    val baseColor = if (accent) c.text.copy(alpha = 0.78f) else c.muted
    val highlightColor = if (c.isDark) androidx.compose.ui.graphics.Color.White else c.text
    Row(
        Modifier.fillMaxWidth().heightIn(min = 32.dp).testTag("thinking-row").semantics(mergeDescendants = true) {}.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LiveStatusShimmerRow(
            snapshot = LiveStatusSnapshot(label = label, icon = icon),
            modifier = Modifier.weight(1f, fill = false),
            style = WorkRowText.copy(fontWeight = if (accent) FontWeight.Medium else FontWeight.Normal),
            baseColor = baseColor,
            highlightColor = highlightColor,
            iconTint = if (accent) c.accent else c.muted.copy(alpha = 0.78f),
        )
    }
}

/**
 * Compact pill mounted on the top-left border of the composer showing the live turn's elapsed work time.
 */
@Composable
internal fun ComposerWorkTimerPill(
    startedAt: Long,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val now = rememberThreadWorkClock(true)
    val elapsed = workingTimerLabel(now - startedAt)
    val animationsOff = rememberAnimationsOff()
    val dotAlpha = if (animationsOff) {
        0.9f
    } else {
        val pulse by rememberInfiniteTransition(label = "composer-timer-pulse").animateFloat(
            initialValue = 0.42f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "composer-timer-dot",
        )
        pulse
    }
    val accessibility = tr("Working for $elapsed", "已工作 $elapsed")
    Surface(
        modifier = modifier
            .testTag("composer-work-timer-pill")
            .semantics(mergeDescendants = true) { contentDescription = accessibility },
        shape = CircleShape,
        color = c.s2,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
        shadowElevation = 1.dp,
    ) {
        Row(
            Modifier.height(20.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(5.5.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .clip(CircleShape)
                    .background(c.accent),
            )
            Text(
                text = elapsed,
                style = TrefoilType.meta.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = c.text.copy(alpha = 0.86f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Compact clickable pill perched next to [ComposerWorkTimerPill] on the top-left composer border,
 * showing the live/settled subagent count and opening the Agents sheet on tap.
 */
@Composable
internal fun ComposerAgentsPill(
    pill: SubagentPill,
    running: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    val dotAlpha = if (!running || animationsOff) {
        0.9f
    } else {
        val pulse by rememberInfiniteTransition(label = "composer-agents-pulse").animateFloat(
            initialValue = 0.42f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "composer-agents-dot",
        )
        pulse
    }
    val displayLabel = if (pill.label.endsWith(" done")) {
        tr(pill.label, "${pill.label.removeSuffix(" done")} 已完成")
    } else {
        pill.label
    }
    Surface(
        modifier = modifier
            .testTag("composer-agents-pill")
            .focusRing(CircleShape)
            .handPointer()
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = pill.accessibilityLabel,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = pill.accessibilityLabel
            },
        shape = CircleShape,
        color = c.s2,
        contentColor = c.text,
        border = BorderStroke(1.dp, if (running) c.blue.copy(alpha = 0.45f) else c.line),
        shadowElevation = 1.dp,
    ) {
        Row(
            Modifier.height(20.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (running) {
                Box(
                    Modifier
                        .size(5.dp)
                        .graphicsLayer { alpha = dotAlpha }
                        .clip(CircleShape)
                        .background(c.blue),
                )
            }
            Icon(
                TfIcons.Agents,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = if (running) c.blue else c.muted,
            )
            Text(
                text = displayLabel,
                style = TrefoilType.meta.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = c.text.copy(alpha = 0.86f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Work that outlives the parent's turn (T3 mobile background status): its title, one line per task, and Details for the
 * Agents sheet. Subagent lines mirror T3 Code's SubagentTimelineLink (avatar + status dot + live progress + tabular timer)
 * and open their child thread. Stop stays per agent in the sheet.
 */
@Composable
internal fun BackgroundWorkRow(
    work: BackgroundWorkUi,
    onOpenThread: ((String) -> Unit)?,
    onOpenAgents: (() -> Unit)?,
    live: Boolean = true,
    subagents: List<Subagent> = emptyList(),
) {
    val c = Tf.colors
    // Disconnected or stale data cannot vouch that the work still runs: no spinner, muted title.
    val spinning = work.waiting && live
    val openAgents = onOpenAgents?.takeIf { work.hasSubagents }
    val subagentsById = remember(subagents) { subagents.associateBy { it.id } }
    val subagentsByChildThread = remember(subagents) {
        subagents.mapNotNull { agent -> agent.childThreadId?.let { it to agent } }.toMap()
    }
    Surface(
        Modifier.fillMaxWidth().testTag("background-work-row"),
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 42.dp)
                    .semantics(mergeDescendants = true) { contentDescription = work.accessibilityLabel }
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (spinning) WorkingSpinner(size = 14.dp) else Icon(TfIcons.Agents, null, Modifier.size(15.dp), tint = c.muted)
                Text(
                    text = work.title,
                    modifier = Modifier.weight(1f),
                    style = WorkRowText.copy(fontWeight = FontWeight.Medium),
                    color = if (spinning) c.blue else c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (openAgents != null) {
                    TextButton(
                        onClick = openAgents,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(tr("Details", "详情"), style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium))
                    }
                }
            }
            if (work.items.isNotEmpty()) {
                HorizontalDivider(color = c.line.copy(alpha = 0.7f))
                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    work.items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 50.dp, end = 12.dp),
                                thickness = 0.5.dp,
                                color = c.line.copy(alpha = 0.55f),
                            )
                        }
                        val matched = if (item.kind == "subagent") {
                            subagentsById[item.taskId] ?: item.childThreadId?.let(subagentsByChildThread::get)
                        } else {
                            null
                        }
                        val threadId = item.childThreadId ?: matched?.childThreadId
                        val open = if (threadId != null && onOpenThread != null) ({ onOpenThread(threadId) }) else null
                        if (matched != null) {
                            val now = rememberThreadWorkClock(matched.isActive && live)
                            val row = remember(matched, now, isChineseLocale()) { subagentTimelineRow(matched, now) }
                            val failedColor = c.red.copy(alpha = .85f)
                            val trailing = TrefoilType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")
                            Row(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 46.dp)
                                    .testTag("background-work-item-${item.taskId}")
                                    .then(
                                        if (open != null) {
                                            Modifier.focusRing().handPointer().clickable(
                                                role = Role.Button,
                                                onClickLabel = tr("Open ${row.title}", "打开 ${row.title}"),
                                                onClick = open,
                                            )
                                        } else Modifier,
                                    )
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SubagentAvatar(row.driver, row.tone)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = row.title,
                                        style = TrefoilType.meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                                        color = c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val subline = listOfNotNull(
                                        row.detail ?: row.statusLabel,
                                        row.runsOn?.let { tr("on $it", "运行于 $it") },
                                    ).joinToString(" · ")
                                    Text(
                                        text = subline,
                                        style = TrefoilType.meta.copy(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal),
                                        color = if (row.failed) failedColor else c.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (row.elapsed != null) {
                                    Text(row.elapsed, style = trailing, color = c.muted, maxLines = 1)
                                }
                                if (open != null) {
                                    Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted.copy(alpha = .7f))
                                }
                            }
                        } else {
                            val badgeIcon = when (item.kind) {
                                "subagent" -> TfIcons.Agents
                                "command" -> TfIcons.Terminal
                                else -> TfIcons.Reasoning
                            }
                            Row(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 40.dp)
                                    .testTag("background-work-item-${item.taskId}")
                                    .then(
                                        if (open != null) {
                                            Modifier.focusRing().handPointer().clickable(
                                                role = Role.Button,
                                                onClickLabel = tr("Open ${item.label}", "打开 ${item.label}"),
                                                onClick = open,
                                            )
                                        } else Modifier,
                                    )
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.size(26.dp)) {
                                    Box(
                                        Modifier.size(24.dp).background(c.s2, CircleShape).border(1.dp, c.line, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(badgeIcon, null, Modifier.size(13.dp), tint = c.muted)
                                    }
                                    if (spinning) {
                                        Box(
                                            Modifier.align(Alignment.BottomEnd)
                                                .size(10.dp)
                                                .background(c.s1, CircleShape)
                                                .padding(1.5.dp)
                                                .background(c.blue, CircleShape),
                                        )
                                    }
                                }
                                Text(
                                    text = item.label,
                                    modifier = Modifier.weight(1f),
                                    style = TrefoilType.meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Normal),
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (open != null) {
                                    Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted.copy(alpha = .7f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A run of `subagent` items: grouped in a subtle T3-style card when 2+ agents run together, or one inline row. */
@Composable
internal fun SubagentActivityRows(activities: List<ToolActivity>, subagents: List<Subagent>, onOpenThread: ((String) -> Unit)?, onOpenAgents: (() -> Unit)?) {
    val agents = remember(activities, subagents) { subagentsForGroup(activities, subagents) }
    if (agents.isEmpty()) return
    val c = Tf.colors
    if (agents.size == 1) {
        SubagentTimelineRow(agents.single(), onOpenThread, onOpenAgents)
    } else {
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                agents.forEachIndexed { index, agent ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 36.dp),
                            thickness = 0.5.dp,
                            color = c.line.copy(alpha = 0.55f),
                        )
                    }
                    key(agent.id) { SubagentTimelineRow(agent, onOpenThread, onOpenAgents) }
                }
            }
        }
    }
}

/** Opens the agent's child thread when it has one, else the Agents sheet; not tappable when neither is available. */
@Composable
internal fun SubagentTimelineRow(subagent: Subagent, onOpenThread: ((String) -> Unit)?, onOpenAgents: (() -> Unit)?) {
    val now = rememberThreadWorkClock(subagent.isActive)
    val row = remember(subagent, now, isChineseLocale()) { subagentTimelineRow(subagent, now) }
    val threadId = row.openThreadId
    val open = if (threadId != null && onOpenThread != null) ({ onOpenThread(threadId) }) else onOpenAgents
    SubagentTimelineRowContent(row, open)
}

@Composable
internal fun SubagentTimelineRowContent(row: SubagentTimelineRowUi, onClick: (() -> Unit)?) {
    val c = Tf.colors
    val failedColor = c.red.copy(alpha = .85f)
    val trailing = TrefoilType.meta.copy(fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("subagent-row-${row.id}")
            .then(if (onClick != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClickLabel = tr("Open ${row.title}", "打开 ${row.title}"), onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = row.accessibilityLabel }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SubagentAvatar(row.driver, row.tone)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.title, Modifier.weight(1f, fill = false), style = TrefoilType.meta.copy(fontSize = 14.sp), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (row.runsOn != null) Text(tr("on ${row.runsOn}", "运行于 ${row.runsOn}"), style = trailing, color = c.muted, maxLines = 1)
            }
            Text(row.detail ?: row.statusLabel, style = TrefoilType.meta.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
                color = if (row.failed) failedColor else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (row.showStatus) Text(row.statusLabel, style = trailing, color = if (row.failed) failedColor else c.muted, maxLines = 1)
        if (row.elapsed != null) Text(row.elapsed, style = trailing, color = c.muted, maxLines = 1)
        if (onClick != null) Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted.copy(alpha = .7f))
    }
}

/** Provider mark in a small circle with a status dot at its corner. */
@Composable
internal fun SubagentAvatar(
    driver: String,
    tone: SubagentTone,
    ringColor: androidx.compose.ui.graphics.Color = Tf.colors.s1,
    provider: ProviderInstance? = null,
) {
    val c = Tf.colors
    val dot = when (tone) { SubagentTone.Working -> c.blue; SubagentTone.Completed -> c.green; SubagentTone.Failed -> c.red; SubagentTone.Stopped -> c.muted.copy(alpha = .6f) }
    val animationsOff = rememberAnimationsOff()
    val dotAlpha = if (tone == SubagentTone.Working && !animationsOff) {
        val pulse by rememberInfiniteTransition(label = "subagent-dot-pulse").animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "subagent-dot-alpha",
        )
        pulse
    } else 1f
    Box(Modifier.size(26.dp)) {
        Box(Modifier.size(24.dp).background(c.s2, CircleShape).border(1.dp, c.line, CircleShape), contentAlignment = Alignment.Center) {
            ProviderMark(driver, null, Modifier.size(14.dp))
        }
        Box(
            Modifier.align(Alignment.BottomEnd)
                .size(10.dp)
                .background(ringColor, CircleShape)
                .padding(1.5.dp)
                .graphicsLayer { alpha = dotAlpha }
                .background(dot, CircleShape),
        )
    }
}
