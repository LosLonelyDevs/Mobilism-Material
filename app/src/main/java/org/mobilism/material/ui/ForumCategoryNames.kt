package org.mobilism.material.ui

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import org.mobilism.material.R
import org.mobilism.material.data.ReleaseCategory

// Forum IDs are stable across languages. Keep new server categories visible until mapped.
internal fun Resources.forumCategoryName(id: Long?, fallback: String): String {
    val label = when (id) {
        1283L, 448L -> R.string.forum_category_adult
        424L -> R.string.forum_category_business_finance
        419L -> R.string.forum_category_calculators
        434L -> R.string.forum_category_communication
        421L -> R.string.forum_category_education
        422L -> R.string.forum_category_emulators
        423L -> R.string.forum_category_entertainment
        431L -> R.string.forum_category_gps
        425L -> R.string.forum_category_health_fitness
        439L -> R.string.forum_category_home_widgets
        426L -> R.string.forum_category_input
        428L -> R.string.forum_category_internet
        1209L -> R.string.forum_category_kids
        430L -> R.string.forum_category_languages
        429L -> R.string.forum_category_media_video
        1288L -> R.string.forum_category_medical
        1332L -> R.string.forum_category_music_audio
        1333L -> R.string.forum_category_news
        432L -> R.string.forum_category_office
        427L -> R.string.forum_category_photography
        433L -> R.string.forum_category_desktop
        435L -> R.string.forum_category_development
        436L -> R.string.forum_category_calendar
        437L -> R.string.forum_category_security
        1335L -> R.string.forum_category_shopping
        1336L -> R.string.forum_category_social
        438L -> R.string.forum_category_system
        440L -> R.string.forum_category_travel
        441L -> R.string.forum_category_religious
        1064L -> R.string.forum_category_themes
        442L -> R.string.forum_category_weather
        443L, 458L -> R.string.forum_category_other
        444L -> R.string.forum_category_software_packages
        447L -> R.string.forum_category_action
        450L -> R.string.forum_category_board
        451L -> R.string.forum_category_card
        452L -> R.string.forum_category_fps
        1048L -> R.string.forum_category_physics
        453L -> R.string.forum_category_racing
        454L -> R.string.forum_category_rpg
        455L -> R.string.forum_category_sports
        456L -> R.string.forum_category_strategy
        457L -> R.string.forum_category_trivia
        459L -> R.string.forum_category_game_packages
        1292L -> R.string.forum_category_romance
        1340L -> R.string.forum_category_erotic
        1293L -> R.string.forum_category_scifi
        1294L -> R.string.forum_category_mystery
        121L -> R.string.forum_category_classics
        1295L -> R.string.forum_category_children
        1285L -> R.string.forum_category_biographies
        122L -> R.string.forum_category_educational
        1345L -> R.string.forum_category_philosophy
        1328L -> R.string.forum_category_food
        545L -> R.string.forum_category_self_help
        1346L -> R.string.forum_category_history
        892L -> R.string.forum_category_technology
        126L -> R.string.forum_category_general
        123L -> R.string.forum_category_magazines
        124L -> R.string.forum_category_audiobooks
        311L -> R.string.forum_category_comics
        1271L -> R.string.forum_category_collections
        899L -> R.string.forum_category_expired
        else -> return fallback
    }
    return getString(label)
}

// The category API retains only the parent name when flattening book subcategories.
private fun Resources.forumGroupName(group: String): String = when (group.lowercase().filter(Char::isLetter)) {
    "fiction", "fictionebooks", "ebooksfiction" -> getString(R.string.forum_category_fiction)
    "nonfiction", "nonfictionebooks", "ebooksnonfiction" -> getString(R.string.forum_category_nonfiction)
    "other", "others" -> getString(R.string.forum_category_other)
    "ebooks" -> getString(R.string.forum_category_ebooks)
    "books" -> getString(R.string.category_section_books)
    "games" -> getString(R.string.category_section_games)
    "apps" -> getString(R.string.category_section_apps)
    else -> group
}

internal fun Resources.localizedCategory(category: ReleaseCategory) = category.copy(
    name = forumCategoryName(category.id, category.name),
    group = category.group?.let { forumGroupName(it) },
)

@Composable
internal fun localizedCategories(items: List<ReleaseCategory>): List<ReleaseCategory> {
    val resources = LocalResources.current
    return remember(items, resources, LocalConfiguration.current.locales) {
        items.map(resources::localizedCategory)
    }
}
