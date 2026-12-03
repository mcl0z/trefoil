/* Live turn rows adapted from T3 Code web TimelineWorkGroupRows.tsx (WorkingTimelineRow, ThinkingTimelineRow),
 * V2LifecycleRow.tsx (SubagentTimelineLink, SubagentAvatar) and mobile floating-working-control.tsx (background status) (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * beam whenever the active phase changes, paired with an optional tabular elapsed timer.
 */
@Composable
internal fun ThinkingRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector = TfIcons.Reasoning,
    startedAt: Long? = null,
    accent: Boolean = false,
) {
    val c = Tf.colors
    val now = rememberThreadWorkClock(startedAt != null)
    val elapsed = startedAt?.let { workingTimerLabel(now - it) }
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
        if (elapsed != null) {
            Text(
                text = "· $elapsed",
                style = WorkRowText.copy(fontSize = 12.5.sp, fontFeatureSettings = "tnum"),
                color = c.muted.copy(alpha = 0.72f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Work that outlives the parent's turn (T3 mobile background status): its title, one line per task, and Details for the
 * Agents sheet. Subagent lines open their child thread. Stop stays per agent in the sheet.
 */
@Composable
internal fun BackgroundWorkRow(work: BackgroundWorkUi, onOpenThread: ((String) -> Unit)?, onOpenAgents: (() -> Unit)?, live: Boolean = true) {
    val c = Tf.colors
    // Disconnected or stale data cannot vouch that the work still runs: no spinner, muted title.
    val spinning = work.waiting && live
    val openAgents = onOpenAgents?.takeIf { work.hasSubagents }
    Surface(Modifier.fillMaxWidth().testTag("background-work-row"), shape = RoundedCornerShape(16.dp), color = c.s1, contentColor = c.text, border = BorderStroke(1.dp, c.line)) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) { contentDescription = work.accessibilityLabel },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (spinning) WorkingSpinner(size = 14.dp) else Icon(TfIcons.Reasoning, null, Modifier.size(14.dp), tint = c.muted)
                Text(work.title, Modifier.weight(1f), style = WorkRowText, color = if (spinning) c.blue else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (openAgents != null) TextButton(onClick = openAgents) { Text(tr("Details", "详情")) }
            }
            work.items.forEach { item ->
                val threadId = item.childThreadId
                val open = if (threadId != null && onOpenThread != null) ({ onOpenThread(threadId) }) else null
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 32.dp).testTag("background-work-item-${item.taskId}")
                        .then(if (open != null) Modifier.focusRing().handPointer().clickable(role = Role.Button, onClickLabel = tr("Open ${item.label}", "打开 ${item.label}"), onClick = open) else Modifier)
                        .padding(start = 22.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(item.label, Modifier.weight(1f), style = TrefoilType.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Normal), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (open != null) Icon(TfIcons.ChevronRight, null, Modifier.size(14.dp), tint = c.muted.copy(alpha = .7f))
                }
            }
        }
    }
}

/** A run of `subagent` items: one inline agent row per agent. */
@Composable
internal fun SubagentActivityRows(activities: List<ToolActivity>, subagents: List<Subagent>, onOpenThread: ((String) -> Unit)?, onOpenAgents: (() -> Unit)?) {
    val agents = remember(activities, subagents) { subagentsForGroup(activities, subagents) }
    Column(Modifier.fillMaxWidth()) {
        agents.forEach { agent -> key(agent.id) { SubagentTimelineRow(agent, onOpenThread, onOpenAgents) } }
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
private fun SubagentAvatar(driver: String, tone: SubagentTone) {
    val c = Tf.colors
    val dot = when (tone) { SubagentTone.Working -> c.blue; SubagentTone.Completed -> c.green; SubagentTone.Failed -> c.red; SubagentTone.Stopped -> c.muted.copy(alpha = .6f) }
    Box(Modifier.size(26.dp)) {
        Box(Modifier.size(24.dp).background(c.s2, CircleShape).border(1.dp, c.line, CircleShape), contentAlignment = Alignment.Center) {
            ProviderMark(driver, null, Modifier.size(14.dp))
        }
        Box(Modifier.align(Alignment.BottomEnd).size(10.dp).background(c.bg, CircleShape).padding(1.5.dp).background(dot, CircleShape))
    }
}
