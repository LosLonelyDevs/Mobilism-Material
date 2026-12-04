package org.mobilism.material.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ContentPreferencesStore(context: Context) {
    private val preferences = context.getSharedPreferences("content-preferences", Context.MODE_PRIVATE)
    private val mutableHideAdult = MutableStateFlow(preferences.getBoolean("hide-adult", false))
    val hideAdult = mutableHideAdult.asStateFlow()

    private val mutableHidden = MutableStateFlow(preferences.getStringSet("hidden-releases", emptySet()).orEmpty()
        .mapNotNull { runCatching { HiddenRelease.decode(it) }.getOrNull() }.sortedBy { it.name.lowercase() })
    val hidden = mutableHidden.asStateFlow()

    fun hide(item: HiddenRelease) {
        if (mutableHidden.value.none { it.matches(item) }) saveHidden((mutableHidden.value + item).sortedBy { it.name.lowercase() })
    }

    fun unhide(item: HiddenRelease) = saveHidden(mutableHidden.value - item)

    private fun saveHidden(items: List<HiddenRelease>) {
        preferences.edit().putStringSet("hidden-releases", items.map { it.encode() }.toSet()).apply()
        mutableHidden.value = items
    }

    private val mutableCustomCategories = MutableStateFlow(preferences.getBoolean("custom-categories-enabled", true))
    val customCategoriesEnabled = mutableCustomCategories.asStateFlow()

    fun setCustomCategoriesEnabled(enabled: Boolean) {
        preferences.edit().putBoolean("custom-categories-enabled", enabled).apply()
        mutableCustomCategories.value = enabled
    }

    fun hideAdult(enabled: Boolean) {
        preferences.edit().putBoolean("hide-adult", enabled).apply()
        mutableHideAdult.value = enabled
    }
}
