/* Slash command menu logic adapted from T3 Code ThreadRouteView (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer

/** An active `/` command token at the cursor in the composer text field. */
internal data class SlashTrigger(
    val rangeStart: Int,
    val rangeEnd: Int,
    val query: String,
)

internal sealed interface SlashMenuAction {
    data object OpenModelPicker : SlashMenuAction
    data object ArmFreshSession : SlashMenuAction
    data class InsertText(val replacement: String) : SlashMenuAction
}

internal enum class SlashMenuCategory(val order: Int) {
    BuiltIn(0),
    Provider(1),
    Skill(2);

    val badge: String
        get() = when (this) {
            BuiltIn -> l10n("Built-in", "内置")
            Provider -> l10n("Command", "命令")
            Skill -> l10n("Skill", "技能")
        }
}

internal data class SlashMenuItem(
    val id: String,
    val category: SlashMenuCategory,
    val matchName: String,
    val label: String,
    val description: String,
    val action: SlashMenuAction,
)

/**
 * Detects a `/` trigger ending at [cursor] (like T3 Code's composer slash menu).
 * Ignores file paths containing additional slashes (e.g. `/Users/me/file`).
 */
internal fun detectSlashTrigger(text: String, cursor: Int): SlashTrigger? {
    if (cursor !in 1..text.length) return null
    var start = cursor
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    if (start >= cursor || text[start] != '/') return null
    val query = text.substring(start + 1, cursor)
    if ('/' in query) return null
    // Avoid firing in the middle of a token that continues with non-whitespace after cursor.
    if (cursor < text.length && !text[cursor].isWhitespace()) return null
    return SlashTrigger(rangeStart = start, rangeEnd = cursor, query = query)
}

/** Replaces the active [trigger] range with [replacement] and places the caret right after it. */
internal fun applySlashMenuSelection(value: TextFieldValue, trigger: SlashTrigger, replacement: String): TextFieldValue {
    val start = trigger.rangeStart.coerceIn(0, value.text.length)
    val end = trigger.rangeEnd.coerceIn(start, value.text.length)
    // Avoid duplicating a trailing space when one already follows the replaced token.
    val effectiveEnd = if (replacement.endsWith(' ') && end < value.text.length && value.text[end] == ' ') end + 1 else end
    val nextText = value.text.replaceRange(start, effectiveEnd, replacement)
    val nextCursor = start + replacement.length
    return TextFieldValue(nextText, TextRange(nextCursor))
}

/**
 * Builds and ranks slash command candidates for [trigger], matching T3 Code's built-in commands,
 * active provider `slashCommands`, and enabled user-invocable `skills`.
 */
internal fun buildSlashMenuItems(
    trigger: SlashTrigger,
    state: ClientState,
    draft: ThreadDraft?,
    hasAttachments: Boolean = false,
): List<SlashMenuItem> {
    val atStart = trigger.rangeStart == 0
    val isDraft = draft != null
    val activeInstanceId = (if (isDraft) draft.model.instanceId else state.selectedModel?.instanceId)
        ?: state.defaultModelSelection?.instanceId
        ?: state.models.firstOrNull()?.instanceId
    val catalog = activeInstanceId?.let { state.providerCommands[it] } ?: ProviderCommandCatalog()

    val canClear = !isDraft && state.messages.isNotEmpty()
    val hasCompactableConversation = !isDraft && state.messages.isNotEmpty()
    val items = mutableListOf<SlashMenuItem>()
    items += SlashMenuItem(
        id = "slash:model",
        category = SlashMenuCategory.BuiltIn,
        matchName = "model",
        label = "/model",
        description = l10n("Switch response model for this thread", "切换当前对话的回复模型"),
        action = SlashMenuAction.OpenModelPicker,
    )
    if (atStart && canClear) {
        items += SlashMenuItem(
            id = "slash:clear",
            category = SlashMenuCategory.BuiltIn,
            matchName = "clear",
            label = "/clear",
            description = l10n("Start a fresh session on your next message", "下一条消息将开启全新上下文会话"),
            action = SlashMenuAction.ArmFreshSession,
        )
    }
    if (atStart && !hasAttachments && sideChatsAvailable(state, isDraft)) {
        items += SlashMenuItem(
            id = "slash:side",
            category = SlashMenuCategory.BuiltIn,
            matchName = "side",
            label = "/side",
            description = l10n("Ask a side question in a new side chat", "在新的旁支对话中提问"),
            action = SlashMenuAction.InsertText("/side "),
        )
        items += SlashMenuItem(
            id = "slash:btw",
            category = SlashMenuCategory.BuiltIn,
            matchName = "btw",
            label = "/btw",
            description = l10n("Same as /side", "同 /side"),
            action = SlashMenuAction.InsertText("/btw "),
        )
    }
    if (atStart) {
        val reserved = buildSet {
            add("model")
            add("side")
            add("btw")
            if (canClear) add("clear")
        }
        val seen = mutableSetOf<String>()
        catalog.slashCommands.forEach { cmd ->
            val key = cmd.name.lowercase()
            if (key in reserved || !seen.add(key)) return@forEach
            if (key == "compact" && !hasCompactableConversation) return@forEach
            items += SlashMenuItem(
                id = "provider-slash-command:${activeInstanceId.orEmpty()}:${cmd.name}",
                category = SlashMenuCategory.Provider,
                matchName = cmd.name,
                label = "/${cmd.name}",
                description = cmd.description ?: cmd.inputHint ?: l10n("Run provider command", "运行提供方命令"),
                action = SlashMenuAction.InsertText("/${cmd.name} "),
            )
        }
    }
    catalog.skills.filter { it.userInvocable }.forEach { skill ->
        items += SlashMenuItem(
            id = "skill:${activeInstanceId.orEmpty()}:${skill.name}",
            category = SlashMenuCategory.Skill,
            matchName = skill.name,
            label = "/skill:${skill.name}",
            description = skill.shortDescription ?: skill.description ?: skill.scope?.let { l10n("$it skill", "$it 技能") } ?: l10n("Run provider skill", "运行提供方技能"),
            action = SlashMenuAction.InsertText("$${skill.name} "),
        )
    }

    val query = trigger.query.trim().trimStart('/').lowercase()
    if (query.isEmpty()) return items
    return items.mapNotNull { item ->
        slashItemScore(item, query)?.let { score -> item to score }
    }.sortedWith(compareBy<Pair<SlashMenuItem, Int>>({ it.second }, { it.first.category.order }, { it.first.matchName.lowercase() }))
        .map { it.first }
}

private fun slashItemScore(item: SlashMenuItem, query: String): Int? {
    if (item.category == SlashMenuCategory.Skill) {
        if (query == "skill") return 0
        val skillQuery = query.removePrefix("skill:")
        if (skillQuery.isEmpty()) return 0
        val nameScore = matchTextScore(item.matchName.lowercase(), skillQuery, exact = 0, prefix = 2, boundary = 4, includes = 6)
        val descScore = matchTextScore(item.description.lowercase(), skillQuery, exact = 20, prefix = 22, boundary = 24, includes = 26)
        val best = listOfNotNull(nameScore, descScore).minOrNull()
        if (best != null) return best
        return if ("skill".startsWith(query)) 100 else null
    }
    val nameScore = matchTextScore(item.matchName.lowercase(), query, exact = 0, prefix = 2, boundary = 4, includes = 6)
    val descScore = matchTextScore(item.description.lowercase(), query, exact = 20, prefix = 22, boundary = 24, includes = 26)
    return listOfNotNull(nameScore, descScore).minOrNull()
}

private fun matchTextScore(value: String, query: String, exact: Int, prefix: Int, boundary: Int, includes: Int): Int? {
    if (value == query) return exact
    if (value.startsWith(query)) return prefix
    val idx = value.indexOf(query)
    if (idx < 0) return null
    val atBoundary = idx > 0 && value[idx - 1] in setOf('-', '_', '/', ' ')
    return if (atBoundary) boundary else includes
}

private val SLASH_MENU_MAX_HEIGHT = 220.dp

@Composable
internal fun SlashCommandMenu(
    items: List<SlashMenuItem>,
    onSelect: (SlashMenuItem) -> Unit,
    selectedIndex: Int = 0,
    onHoverIndex: ((Int) -> Unit)? = null,
) {
    val c = Tf.colors
    val shape = RoundedCornerShape(16.dp)
    val listState = rememberLazyListState()
    val safeSelected = if (items.isEmpty()) -1 else selectedIndex.coerceIn(0, items.lastIndex)
    LaunchedEffect(safeSelected, items.size) {
        if (safeSelected < 0) return@LaunchedEffect
        val info = listState.layoutInfo
        val isFullyVisible = info.visibleItemsInfo.any {
            it.index == safeSelected &&
                it.offset >= info.viewportStartOffset &&
                it.offset + it.size <= info.viewportEndOffset
        }
        if (!isFullyVisible) {
            listState.animateScrollToItem(safeSelected)
        }
    }
    Surface(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .testTag("slash-command-menu"),
        shape = shape,
        color = c.s1,
        contentColor = c.text,
        border = BorderStroke(1.dp, c.line),
        shadowElevation = 4.dp,
    ) {
        if (items.isEmpty()) {
            Text(
                tr("No matching command.", "没有匹配的命令。"),
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp).testTag("slash-command-empty"),
                style = TrefoilType.meta,
                color = c.muted,
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = SLASH_MENU_MAX_HEIGHT),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    val selected = index == safeSelected
                    val rowShape = RoundedCornerShape(10.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .clip(rowShape)
                            .background(if (selected) c.s2 else Color.Transparent)
                            .heightIn(min = 44.dp)
                            .then(
                                if (onHoverIndex != null) {
                                    Modifier.pointerInput(index, onHoverIndex) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                if (event.type == PointerEventType.Enter) {
                                                    onHoverIndex(index)
                                                }
                                            }
                                        }
                                    }
                                } else Modifier,
                            )
                            .focusRing(rowShape)
                            .handPointer()
                            .clickable(role = Role.Button, onClick = { onSelect(item) })
                            .padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
                            .testTag("slash-command-item:${item.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .width(2.5.dp)
                                .height(20.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) c.accent else Color.Transparent),
                        )
                        Icon(
                            slashItemIcon(item),
                            null,
                            Modifier.size(16.dp),
                            tint = when {
                                selected -> c.accent
                                item.category == SlashMenuCategory.Skill -> c.accent
                                else -> c.muted
                            },
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                item.label,
                                style = TrefoilType.mono.copy(fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.description.isNotBlank()) {
                                Text(
                                    item.description,
                                    style = TrefoilType.meta.copy(fontSize = 12.sp),
                                    color = c.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            item.category.badge,
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) c.s3 else c.s2)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            style = TrefoilType.meta.copy(fontSize = 11.sp),
                            color = c.muted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun slashItemIcon(item: SlashMenuItem): ImageVector = when {
    item.id == "slash:model" -> TfIcons.Sparkle
    item.id == "slash:clear" -> TfIcons.Refresh
    item.id == "slash:side" || item.id == "slash:btw" -> TfIcons.Agents
    item.category == SlashMenuCategory.Skill -> TfIcons.Bolt
    else -> TfIcons.Terminal
}
