package org.mobilism.material.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ReleaseDisplayStore internal constructor(initiallyExpanded: Boolean, private val save: (Boolean) -> Unit) {
    private val mutableTourSeen = MutableStateFlow(false)
    val downloadsTourSeen = mutableTourSeen.asStateFlow()
    private var saveTour: () -> Unit = {}

    constructor(context: Context) : this(
        context.getSharedPreferences("material-release-display", Context.MODE_PRIVATE).getBoolean("description-expanded", true),
        { expanded -> context.getSharedPreferences("material-release-display", Context.MODE_PRIVATE)
            .edit().putBoolean("description-expanded", expanded).apply() },
    ) {
        val preferences = context.getSharedPreferences("material-release-display", Context.MODE_PRIVATE)
        mutableTourSeen.value = preferences.getBoolean("downloads-tour-seen", false)
        saveTour = { preferences.edit().putBoolean("downloads-tour-seen", true).apply() }
    }

    fun dismissDownloadsTour() {
        if (mutableTourSeen.value) return
        mutableTourSeen.value = true
        saveTour()
    }

    private val mutableExpanded = MutableStateFlow(initiallyExpanded)
    val descriptionExpanded = mutableExpanded.asStateFlow()

    fun setDescriptionExpanded(expanded: Boolean) {
        if (mutableExpanded.value == expanded) return
        save(expanded)
        mutableExpanded.value = expanded
    }
}
