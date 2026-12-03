package com.tajchert.trefoil.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tajchert.trefoil.ui.adaptive.TfIconButton
import java.util.Locale

/**
 * Dialog for editing the text of a queued follow-up message in place.
 * Preserves existing attachments on the server by sending only updated text via `queued-run.edit`.
 */
@Composable
internal fun QueuedMessageEditDialog(
    initialText: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val c = Tf.colors
    var draft by rememberSaveable(initialText) { mutableStateOf(initialText) }
    val trimmed = draft.trim()

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .testTag("queued-edit-dialog"),
            shape = RoundedCornerShape(24.dp),
            color = c.s1,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = tr("Edit queued message", "编辑排队消息"),
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = c.s2,
                    border = BorderStroke(1.dp, c.line),
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 88.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("queued-edit-input"),
                        enabled = !busy,
                        textStyle = TrefoilType.preview.copy(color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        maxLines = 6,
                        decorationBox = { innerTextField ->
                            Box {
                                if (draft.isEmpty()) {
                                    Text(
                                        text = tr("Message", "消息内容"),
                                        style = TrefoilType.preview,
                                        color = c.muted,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !busy,
                        modifier = Modifier.testTag("queued-edit-cancel"),
                    ) {
                        Text(tr("Cancel", "取消"))
                    }
                    TextButton(
                        onClick = { onSave(trimmed) },
                        enabled = !busy && trimmed.isNotEmpty(),
                        modifier = Modifier.testTag("queued-edit-save"),
                    ) {
                        Text(if (busy) tr("Saving…", "保存中…") else tr("Save", "保存"))
                    }
                }
            }
        }
    }
}

/**
 * Native Android speech-to-text trigger button backed by [RecognizerIntent.ACTION_RECOGNIZE_SPEECH].
 * Automatically selects Chinese or English recognition locale and reports unavailability when no
 * speech recognition service is present on the device.
 */
@Composable
internal fun ComposerVoiceButton(
    enabled: Boolean,
    onResult: (String) -> Unit,
    onUnavailable: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    val locales = LocalConfiguration.current.locales
    val activeLocale = if (locales.isEmpty) Locale.getDefault() else locales[0]
    val recognitionLanguage = if (isChineseLocale(activeLocale)) {
        "zh-CN"
    } else {
        activeLocale.toLanguageTag().ifBlank { "en-US" }
    }
    val promptText = tr("Speak to insert text", "请说话以输入文本")
    val unavailableMessage = tr(
        "Speech recognition is not available on this device.",
        "当前设备不支持语音识别服务。",
    )
    val label = tr("Voice input", "语音输入")

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { activityResult ->
        if (activityResult.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = activityResult.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (spoken.isNotEmpty()) {
            onResult(spoken)
        }
    }

    TfIconButton(
        icon = TfIcons.Mic,
        label = label,
        onClick = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognitionLanguage)
                putExtra(RecognizerIntent.EXTRA_PROMPT, promptText)
            }
            try {
                launcher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                onUnavailable(unavailableMessage)
            } catch (_: SecurityException) {
                onUnavailable(unavailableMessage)
            }
        },
        modifier = modifier
            .size(40.dp)
            .testTag("composer-voice-button"),
        enabled = enabled,
        tint = c.muted,
        iconSize = 20.dp,
        tooltip = label,
    )
}
