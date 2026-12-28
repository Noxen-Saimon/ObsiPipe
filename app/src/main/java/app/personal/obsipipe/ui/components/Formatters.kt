package app.personal.obsipipe.ui.components

import android.text.Html
import java.util.Locale

fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "0:00"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}

fun formatDurationMs(ms: Long): String = formatDuration((ms.coerceAtLeast(0L)) / 1000L)

fun formatCompactCount(count: Long): String {
    if (count < 0L) return ""
    return when {
        count >= 1_000_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000_000.0)
        count >= 1_000_000L -> String.format(Locale.US, "%.1fjt", count / 1_000_000.0)
        count >= 1_000L -> String.format(Locale.US, "%.1frb", count / 1_000.0)
        else -> count.toString()
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unitIndex])
}

fun cleanHtmlDescription(raw: String): String {
    if (raw.isBlank()) return ""
    val spanned = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
    return spanned
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}
