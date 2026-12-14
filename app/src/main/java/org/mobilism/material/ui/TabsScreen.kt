package org.mobilism.material.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import org.mobilism.material.R
import org.mobilism.material.data.ContentSection
import org.mobilism.material.designsystem.*
import org.mobilism.material.settings.AppearanceState
import org.mobilism.material.settings.AppearanceStore
import org.mobilism.material.settings.LandingPage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabsScreen(state: AppearanceState, store: AppearanceStore, categoryPage: Boolean,
    page: LandingPage, onSelect: (LandingPage) -> Unit, onBack: () -> Unit) {
    val tabs = state.tabOrder.filter { categoryPage || it != BrowseTab.Categories }
    val visible = state.visibleBrowseTabs(categoryPage)
    val current = if (page.tab in visible) page else page.copy(tab = visible.first())
    var choosing by rememberSaveable { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(title = { AppHeading(stringResource(R.string.appearance_tabs), HeadingLevel.Page) },
            navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack) })
    }) { padding ->
        SettingsList(Modifier.padding(padding)) {
            item {
                SettingsNavigationRow(stringResource(R.string.settings_default_landing_page),
                    stringResource(R.string.settings_landing_destination, current.section.categorySectionLabel(),
                        stringResource(current.tab.labelRes)), Icons.Outlined.Home) { choosing = true }
            }
            item { SettingsSectionLabel(stringResource(R.string.appearance_browse_tabs)) }
            item {
                TabOrder(tabs, visible, store::reorderTabs) { tab, checked ->
                    store.browseTab(tab, checked, categoryPage)
                    if (!checked && current.tab == tab) {
                        onSelect(current.copy(tab = store.state.value.visibleBrowseTabs(categoryPage).first()))
                    }
                }
            }
        }
    }
    if (choosing) DefaultTabDialog(current, visible, onDismiss = { choosing = false }) {
        onSelect(it)
        choosing = false
    }
}

@Composable
private fun TabOrder(tabs: List<BrowseTab>, visible: List<BrowseTab>, reorder: (List<BrowseTab>) -> Unit,
    onToggle: (BrowseTab, Boolean) -> Unit) {
    var dragging by remember(tabs) { mutableIntStateOf(-1) }
    var distance by remember(tabs) { mutableFloatStateOf(0f) }
    var step by remember { mutableFloatStateOf(1f) }
    val up = stringResource(R.string.tab_move_up)
    val down = stringResource(R.string.tab_move_down)
    fun target() = (dragging + (distance / step).roundToInt()).coerceIn(tabs.indices)
    fun move(from: Int, to: Int): Boolean {
        if (from != to) reorder(tabs.toMutableList().apply { add(to, removeAt(from)) })
        return true
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        tabs.forEachIndexed { index, tab ->
            key(tab) {
                val active = dragging == index
                val checked = tab in visible
                val enabled = !checked || visible.size > 1
                val shift = when {
                    dragging < 0 -> 0f
                    index > dragging && index <= target() -> -step
                    index < dragging && index >= target() -> step
                    else -> 0f
                }
                val offset by animateFloatAsState(shift, label = "tab position")
                Surface(
                    modifier = Modifier.fillMaxWidth().zIndex(if (active) 1f else 0f)
                        .offset { IntOffset(0, (if (active) distance else if (dragging < 0) 0f else offset).roundToInt()) }
                        .onSizeChanged { step = it.height.toFloat() }.padding(vertical = 2.dp),
                    shape = MaterialTheme.shapes.large,
                    shadowElevation = if (active) 6.dp else 0.dp,
                    color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).toggleable(checked, enabled, Role.Checkbox) { onToggle(tab, it) }
                            .semantics {
                                customActions = buildList {
                                    if (index > 0) add(CustomAccessibilityAction(up) { move(index, index - 1) })
                                    if (index < tabs.lastIndex) add(CustomAccessibilityAction(down) { move(index, index + 1) })
                                }
                            }.heightIn(min = 56.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Checkbox(checked, null, enabled = enabled)
                            Text(stringResource(tab.labelRes), style = MaterialTheme.typography.titleMedium)
                        }
                        Box(Modifier.size(56.dp).testTag("drag-${tab.name}").pointerInput(tabs) {
                            detectVerticalDragGestures(
                                onDragStart = { dragging = index; distance = 0f },
                                onDragCancel = { dragging = -1 },
                                onDragEnd = { move(index, target()); dragging = -1 },
                            ) { change, dy ->
                                change.consume()
                                distance = (distance + dy).coerceIn(-index * step, (tabs.lastIndex - index) * step)
                            }
                        }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DefaultTabDialog(page: LandingPage, visible: List<BrowseTab>, onDismiss: () -> Unit,
    onSelect: (LandingPage) -> Unit) {
    var section by rememberSaveable { mutableStateOf(page.section) }
    var tab by rememberSaveable(page.tab) { mutableStateOf(page.tab) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(16.dp).size(width = 360.dp, height = 536.dp).testTag("default-tab-dialog"),
        icon = { Icon(Icons.Outlined.Home, null) },
        title = { Text(stringResource(R.string.settings_default_landing_page)) },
        text = {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.tab_section), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ContentSection.entries.forEach { item ->
                        FilterChip(section == item, { section = item }, label = { Text(item.categorySectionLabel()) })
                    }
                }
                Text(stringResource(R.string.tab_choice), Modifier.padding(top = 12.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visible.forEach { item ->
                        val selected = tab == item
                        Surface(shape = MaterialTheme.shapes.medium,
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent) {
                            Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { tab = item }
                                .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(when (item) {
                                    BrowseTab.Home -> Icons.Outlined.Home
                                    BrowseTab.Latest -> Icons.Outlined.Schedule
                                    BrowseTab.Top -> Icons.Outlined.TrendingUp
                                    BrowseTab.Categories -> Icons.Outlined.Category
                                }, null)
                                Text(stringResource(item.labelRes), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                RadioButton(selected, null)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.forum_comment_cancel)) } },
        confirmButton = { Button({ onSelect(LandingPage(section, tab)) }) { Text(stringResource(R.string.category_save)) } },
    )
}
