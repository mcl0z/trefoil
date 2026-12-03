package com.tajchert.trefoil.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/** True when the active locale uses Chinese (Simplified / Traditional / generic `zh`). */
internal fun isChineseLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("zh", ignoreCase = true)

/** Non-composable bilingual helper for pure presentation formatters and labels. */
internal fun l10n(en: String, zh: String): String = if (isChineseLocale()) zh else en

/** Composable bilingual helper reacting to Android configuration locale changes. */
@Composable
internal fun tr(en: String, zh: String): String {
    val locales = LocalConfiguration.current.locales
    val locale = if (locales.isEmpty) null else locales[0]
    return if (locale != null) (if (isChineseLocale(locale)) zh else en) else l10n(en, zh)
}
