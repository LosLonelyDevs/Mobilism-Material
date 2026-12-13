package org.mobilism.material.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DeveloperPreferences(val enabled: Boolean = false, val verboseLogging: Boolean = false,
    val debridEnabled: Boolean = true,
    val markdownSyntax: Boolean = false, val manualNoticeChecks: Boolean = false,
    val batchDownloads: Boolean = false, val releaseOverview: Boolean = false, val categoryPage: Boolean = false) {
    val categoryPageActive: Boolean get() = enabled && categoryPage
    val markdownSyntaxActive: Boolean get() = enabled && markdownSyntax
}

class DeveloperPreferencesStore(context: Context) {
    private val preferences = context.getSharedPreferences("material-developer", Context.MODE_PRIVATE)
    private val enabled = preferences.getBoolean("enabled", false)
    private val mutableState = MutableStateFlow(DeveloperPreferences(enabled = enabled,
        verboseLogging = enabled && preferences.getBoolean("verbose-logging", false),
        debridEnabled = preferences.getBoolean("debrid-enabled", true),
        markdownSyntax = preferences.getBoolean("markdown-syntax", false),
        releaseOverview = enabled && preferences.getBoolean("release-overview", false),
        categoryPage = enabled && preferences.getBoolean("category-page", false),
        manualNoticeChecks = enabled && preferences.getBoolean("manual-notice-checks", false),
        batchDownloads = enabled && preferences.getBoolean("batch-downloads", false)))
    val state = mutableState.asStateFlow()

    fun unlock() = save(mutableState.value.copy(enabled = true))

    fun disable() = save(mutableState.value.copy(enabled = false, verboseLogging = false, manualNoticeChecks = false,
        batchDownloads = false, releaseOverview = false, categoryPage = false))

    fun setCategoryPage(enabled: Boolean) {
        if (mutableState.value.enabled) save(mutableState.value.copy(categoryPage = enabled))
    }

    fun setReleaseOverview(enabled: Boolean) {
        if (mutableState.value.enabled) save(mutableState.value.copy(releaseOverview = enabled))
    }

    fun setBatchDownloads(enabled: Boolean) {
        if (mutableState.value.enabled) save(mutableState.value.copy(batchDownloads = enabled))
    }

    fun setVerboseLogging(enabled: Boolean) {
        if (mutableState.value.enabled) save(mutableState.value.copy(verboseLogging = enabled))
    }

    fun setDebridEnabled(enabled: Boolean) {
        if (mutableState.value.enabled) save(mutableState.value.copy(debridEnabled = enabled))
    }

    fun setMarkdownSyntax(enabled: Boolean) {
        if (mutableState.value.enabled) save(mutableState.value.copy(markdownSyntax = enabled))
    }

    fun setManualNoticeChecks(enabled: Boolean) {
        if (mutableState.value.enabled) save(mutableState.value.copy(manualNoticeChecks = enabled))
    }

    private fun save(value: DeveloperPreferences) {
        preferences.edit().remove("unlocked").putBoolean("enabled", value.enabled)
            .putBoolean("verbose-logging", value.verboseLogging).putBoolean("debrid-enabled", value.debridEnabled)
            .putBoolean("markdown-syntax", value.markdownSyntax)
            .putBoolean("batch-downloads", value.batchDownloads)
            .putBoolean("release-overview", value.releaseOverview)
            .putBoolean("category-page", value.categoryPage)
            .putBoolean("manual-notice-checks", value.manualNoticeChecks).apply()
        mutableState.value = value
    }
}
