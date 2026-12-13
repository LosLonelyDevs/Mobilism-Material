package org.mobilism.material.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import java.time.Instant
import java.time.ZoneId
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import org.mobilism.material.R
import org.mobilism.material.data.Alphabetical
import org.mobilism.material.data.CategoryNameException
import org.mobilism.material.data.ContentSection
import org.mobilism.material.data.CustomCategory
import org.mobilism.material.data.CustomCategoryStore
import org.mobilism.material.data.Release
import org.mobilism.material.data.ReleaseCategory
import org.mobilism.material.data.ReleaseTitles
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.AppIconToggleButton
import org.mobilism.material.designsystem.AppSearchField
import org.mobilism.material.designsystem.AppTextButton
import org.mobilism.material.designsystem.ExpressiveCard

internal data class CategoryChoice(val forum: ReleaseCategory? = null, val custom: CustomCategory? = null) {
    val key: String get() = forum?.let { "forum-${it.id}" } ?: "custom-${checkNotNull(custom).id}"
    val name: String get() = forum?.name ?: checkNotNull(custom).name
    fun group(deviceLabel: String): String? = forum?.group ?: custom?.let { deviceLabel }
}

internal fun categoryChoices(forum: List<ReleaseCategory>, custom: List<CustomCategory>): List<CategoryChoice> =
    Alphabetical.sorted(forum.map { CategoryChoice(forum = it) } + custom.map { CategoryChoice(custom = it) }) { it.name }

@Composable
internal fun ContentSection.categorySectionLabel() = stringResource(when (this) {
    ContentSection.Apps -> R.string.category_section_apps
    ContentSection.Games -> R.string.category_section_games
    ContentSection.Books -> R.string.category_section_books
})

@Composable
private fun CategoryEditor(category: CustomCategory? = null, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by rememberSaveable(category?.id) { mutableStateOf(category?.name.orEmpty()) }
    var description by rememberSaveable(category?.id) { mutableStateOf(category?.description.orEmpty()) }
    var error by rememberSaveable(category?.id) { mutableStateOf<Int?>(null) }
    var icon by rememberSaveable(category?.id) { mutableStateOf(category?.icon ?: "tag") }
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) {
        CategoryIconPicker(icon, onPick = { icon = it; picking = false }, onDismiss = { picking = false })
        return
    }
    AlertDialog(onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(if (category == null) R.string.category_create else R.string.category_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val labelInset = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallFloatingActionButton(onClick = { picking = true },
                        modifier = Modifier.padding(top = labelInset).fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true)) {
                        Icon(ImageVector.vectorResource(categoryIcon(null, icon).drawable), stringResource(R.string.category_choose_icon))
                    }
                    OutlinedTextField(name, { name = it; error = null }, Modifier.weight(1f),
                        label = { Text(stringResource(R.string.category_name)) }, singleLine = true, isError = error != null)
                }
                error?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.category_description)) }, maxLines = 3)
            }
        },
        confirmButton = { AppTextButton(stringResource(R.string.category_save), {
            try { onSave(name, description, icon); onDismiss() }
            catch (invalid: CategoryNameException) { error = invalid.reason }
        }) },
        dismissButton = { AppTextButton(stringResource(R.string.download_cancel_action), onDismiss) },
    )
}

@Composable
private fun CategoryIconPicker(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val terms = query.trim().lowercase().split(Regex("\\s+"))
    val matches = categoryIcons.filter { icon ->
        val words = icon.key.replace('-', ' ') + " " + icon.keywords + " " + stringResource(icon.label).lowercase()
        terms.all(words::contains)
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.category_choose_icon)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppSearchField(query, { query = it }, stringResource(R.string.category_search_icons), searchIcon = Icons.Outlined.Search)
                if (matches.isEmpty()) Text(stringResource(R.string.category_no_icons))
                else LazyVerticalGrid(GridCells.Adaptive(48.dp), Modifier.fillMaxWidth().heightIn(max = 288.dp)) {
                    items(matches, key = { it.key }) { icon ->
                        AppIconToggleButton(ImageVector.vectorResource(icon.drawable), stringResource(icon.label), selected == icon.key,
                            MaterialTheme.colorScheme.primary, { onPick(icon.key) })
                    }
                }
            }
        }, confirmButton = { AppTextButton(stringResource(R.string.download_cancel_action), onDismiss) })
}

@Composable
fun CategoryAssignmentSheet(release: Release, store: CustomCategoryStore, onDismiss: () -> Unit,
    onManage: (ContentSection) -> Unit) {
    val state by store.state.collectAsStateWithLifecycle()
    val section = release.section ?: return
    val assigned = state.memberships(release)
    // Keep pending edits when returning from Manage and pick up any assignments changed there.
    var added by rememberSaveable(release.id, section) { mutableStateOf(emptyList<String>()) }
    var removed by rememberSaveable(release.id, section) { mutableStateOf(emptyList<String>()) }
    // A modal window taking focus during predictive back can cancel the pop to this release.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (lifecycle != Lifecycle.State.RESUMED) return
    val selected = (assigned + added) - removed.toSet()
    fun select(id: String, checked: Boolean) {
        added = if (checked && id !in assigned) (added - id) + id else added - id
        removed = if (!checked && id in assigned) (removed - id) + id else removed - id
    }
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) CategoryEditor(onDismiss = { creating = false }, onSave = { name, description, icon ->
        select(store.create(section, name, description, icon).id, true)
    })
    FilterSheet(onDismiss = onDismiss, onApply = { store.assign(release, selected) }, applyEnabled = true,
        headerAction = { AppTextButton(stringResource(R.string.category_manage), { onManage(section) }) },
        title = stringResource(R.string.category_assignment_title), applyLabel = stringResource(R.string.category_save_assignments)) {
        item("create") { AppTextButton(stringResource(R.string.category_create), { creating = true }) }
        items(state.categories(section), key = { it.id }) { category ->
            val checked = category.id in selected
            Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox,
                onValueChange = { select(category.id, it) }).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Checkbox(checked, onCheckedChange = null)
                Icon(ImageVector.vectorResource(categoryIcon(null, category.icon).drawable), null)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(category.name, style = MaterialTheme.typography.bodyLarge)
                    if (category.description.isNotBlank()) Text(category.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (state.categories(section).isEmpty()) item("empty") {
            Text(stringResource(R.string.category_empty), Modifier.padding(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomCategoriesScreen(section: ContentSection, store: CustomCategoryStore, onBack: () -> Unit,
    onRelease: (Long) -> Unit) {
    val state by store.state.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = state.categories.firstOrNull { it.id == selectedId && it.section == section }
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val back = { if (selectedId != null) selectedId = null else onBack() }
    androidx.activity.compose.BackHandler(selectedId != null) { selectedId = null }
    if (editing) CategoryEditor(selected, onDismiss = { editing = false }, onSave = { name, description, icon ->
        if (selected == null) store.create(section, name, description, icon) else store.update(selected.id, name, description, icon)
    })
    if (deleting && selected != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.category_delete_title, selected.name)) },
        text = { Text(stringResource(R.string.category_delete_message)) },
        confirmButton = { AppTextButton(stringResource(R.string.category_delete_confirm), { store.delete(selected.id); deleting = false; selectedId = null }) },
        dismissButton = { AppTextButton(stringResource(R.string.download_cancel_action), { deleting = false }) },
    )
    Scaffold(topBar = { TopAppBar(
        title = { AppHeading(selected?.name ?: stringResource(R.string.release_categories), HeadingLevel.Page) },
        navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), back) },
        actions = {
            if (selected == null) AppIconButton(Icons.Outlined.Add, stringResource(R.string.category_create), { editing = true })
            else {
                AppIconButton(Icons.Outlined.Edit, stringResource(R.string.category_edit), { editing = true })
                AppIconButton(Icons.Outlined.DeleteOutline, stringResource(R.string.category_delete), { deleting = true })
            }
        },
    ) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (selected == null) {
                item("section") { Text(stringResource(R.string.category_device_section, section.categorySectionLabel()), style = MaterialTheme.typography.bodyMedium) }
                items(state.categories(section), key = { it.id }) { category ->
                    val count = state.items.count { category.id in it.categoryIds }
                    ExpressiveCard({ selectedId = category.id }, Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(ImageVector.vectorResource(categoryIcon(null, category.icon).drawable), null)
                                AppHeading(category.name, HeadingLevel.Section, style = MaterialTheme.typography.titleLarge)
                            }
                            Text(pluralStringResource(R.plurals.category_items, count, count), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (state.categories(section).isEmpty()) item("empty") { Text(stringResource(R.string.category_empty)) }
            } else {
                val members = Alphabetical.sorted(state.items.filter { selected.id in it.categoryIds }) {
                    ReleaseTitles.parse(it.release.title, section).name
                }
                if (selected.description.isNotBlank()) item("description") {
                    Text(selected.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item("hint") { Text(stringResource(R.string.category_assign_hint), style = MaterialTheme.typography.bodyMedium) }
                items(members, key = { it.id }) { item ->
                    val title = ReleaseTitles.parse(item.release.title, section)
                    val isApp = section == ContentSection.Apps
                    val subtitle = if (isApp && item.release.publishedAt > 0) {
                        val date = Instant.ofEpochSecond(item.release.publishedAt).atZone(ZoneId.systemDefault()).format(dateFormatter())
                        val details = title.copy(version = null).subtitle.takeIf(String::isNotBlank)
                        listOfNotNull(title.version?.let { stringResource(R.string.follow_version, it) }, date, details).joinToString(" · ")
                    } else title.subtitle
                    ExpressiveCard({ onRelease(item.release.id) }, Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (isApp) item.release.homeArtwork?.let { image ->
                                ReleaseArtwork(image, null, Modifier.size(48.dp).clip(MaterialTheme.shapes.medium),
                                    contentScale = ContentScale.Crop)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                AppHeading(title.name, HeadingLevel.Subsection, style = MaterialTheme.typography.titleMedium)
                                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
                            }
                            AppIconButton(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.category_remove_member, title.name, selected.name), {
                                store.remove(item.id, selected.id)
                            })
                        }
                    }
                }
                if (members.isEmpty()) item("empty") { Text(stringResource(R.string.category_empty_members)) }
            }
        }
    }
}
