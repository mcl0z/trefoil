package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import com.tajchert.trefoil.ui.platform.platformIsChineseLocale
import java.util.Locale

/** True when the active locale uses Chinese (Simplified / Traditional / generic `zh`). */
internal fun isChineseLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("zh", ignoreCase = true)

/** Non-composable bilingual helper for pure presentation formatters and labels. */
internal fun l10n(en: String, zh: String): String = if (isChineseLocale()) zh else en

/** Composable bilingual helper reacting to platform locale changes. */
@Composable
internal fun tr(en: String, zh: String): String = if (platformIsChineseLocale()) zh else en
