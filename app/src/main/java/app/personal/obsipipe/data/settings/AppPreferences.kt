package app.personal.obsipipe.data.settings

import android.content.Context
import app.personal.obsipipe.data.sponsorblock.SponsorBlockClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UserSettings(
    val amoledDark: Boolean = false,
    val sponsorBlockEnabled: Boolean = true,
    val sponsorCategories: Set<String> = SponsorBlockClient.DEFAULT_CATEGORIES,
    val preferredQualityHeight: Int = 720,
    val downloadThreads: Int = 4,
    val autoplayRelated: Boolean = true,
)

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("obsipipe_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private fun readSettings(): UserSettings = UserSettings(
        amoledDark = prefs.getBoolean(KEY_AMOLED, false),
        sponsorBlockEnabled = prefs.getBoolean(KEY_SB_ENABLED, true),
        sponsorCategories = prefs.getStringSet(KEY_SB_CATS, SponsorBlockClient.DEFAULT_CATEGORIES)
            ?.toSet() ?: SponsorBlockClient.DEFAULT_CATEGORIES,
        preferredQualityHeight = prefs.getInt(KEY_QUALITY, 720),
        downloadThreads = prefs.getInt(KEY_THREADS, 4).coerceIn(1, 8),
        autoplayRelated = prefs.getBoolean(KEY_AUTOPLAY, true),
    )

    fun setAmoledDark(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AMOLED, enabled).apply()
        _settings.value = _settings.value.copy(amoledDark = enabled)
    }

    fun setSponsorBlockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SB_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(sponsorBlockEnabled = enabled)
    }

    fun toggleSponsorCategory(category: String) {
        val next = _settings.value.sponsorCategories.toMutableSet()
        if (!next.add(category)) next.remove(category)
        prefs.edit().putStringSet(KEY_SB_CATS, next).apply()
        _settings.value = _settings.value.copy(sponsorCategories = next)
    }

    fun setPreferredQuality(height: Int) {
        prefs.edit().putInt(KEY_QUALITY, height).apply()
        _settings.value = _settings.value.copy(preferredQualityHeight = height)
    }

    fun setDownloadThreads(threads: Int) {
        val clamped = threads.coerceIn(1, 8)
        prefs.edit().putInt(KEY_THREADS, clamped).apply()
        _settings.value = _settings.value.copy(downloadThreads = clamped)
    }

    fun setAutoplayRelated(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOPLAY, enabled).apply()
        _settings.value = _settings.value.copy(autoplayRelated = enabled)
    }

    companion object {
        private const val KEY_AMOLED = "amoled_dark"
        private const val KEY_SB_ENABLED = "sb_enabled"
        private const val KEY_SB_CATS = "sb_categories"
        private const val KEY_QUALITY = "preferred_quality"
        private const val KEY_THREADS = "download_threads"
        private const val KEY_AUTOPLAY = "autoplay_related"
    }
}
