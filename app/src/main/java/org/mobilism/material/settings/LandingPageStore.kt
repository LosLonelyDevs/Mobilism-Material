package org.mobilism.material.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.FeedOrder
import org.mobilism.material.ui.BrowseTab

data class LandingPage(val section: ContentSection = ContentSection.Apps, val tab: BrowseTab = BrowseTab.Home) {
    constructor(section: ContentSection, order: FeedOrder) : this(section, BrowseTab.valueOf(order.name))

    val order: FeedOrder? get() = FeedOrder.entries.find { it.name == tab.name }

    companion object {
        fun parse(section: String?, order: String?) = LandingPage(
            ContentSection.entries.firstOrNull { it.name == section } ?: ContentSection.Apps,
            BrowseTab.entries.firstOrNull { it.name == order } ?: BrowseTab.Home,
        )
    }
}

class LandingPageStore(context: Context) {
    private val preferences = context.getSharedPreferences("material-navigation", Context.MODE_PRIVATE)
    // Keep a saved section from earlier versions until a landing page is chosen.
    private val mutableState = MutableStateFlow(LandingPage.parse(
        preferences.getString("landing-section", null) ?: preferences.getString("section", null),
        preferences.getString("landing-order", null),
    ))
    val state = mutableState.asStateFlow()

    fun select(value: LandingPage) {
        preferences.edit().putString("landing-section", value.section.name)
            .putString("landing-order", value.tab.name).apply()
        mutableState.value = value
    }
}
