package org.mobilism.material.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import org.mobilism.material.designsystem.AppSurface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.mobilism.material.R
import org.mobilism.material.BuildConfig
import org.mobilism.material.data.HiddenRelease
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import org.mobilism.material.data.SupportedHost
import org.mobilism.material.designsystem.AppSearchField
import org.mobilism.material.data.DebridAccount
import org.mobilism.material.data.Alphabetical
import org.mobilism.material.data.DebridProvider
import org.mobilism.material.data.DebridRepository
import org.mobilism.material.data.DebridState
import org.mobilism.material.data.HostOrder
import org.mobilism.material.designsystem.AppIconButton
import org.mobilism.material.designsystem.ExpressiveButton
import org.mobilism.material.designsystem.LoadingState
import org.mobilism.material.designsystem.LocalAppTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: DebridState, repository: DebridRepository, onAppearance: () -> Unit, onDownloads: () -> Unit, onBack: () -> Unit,
    hideAdult: Boolean = false, onHideAdult: (Boolean) -> Unit = {}, onAbout: () -> Unit = {},
    developer: org.mobilism.material.settings.DeveloperPreferences = org.mobilism.material.settings.DeveloperPreferences(),
    onDeveloperOptions: () -> Unit = {}, diagnostics: org.mobilism.material.settings.DiagnosticLogStore? = null,
    preferredHosts: Set<String> = emptySet(),
    dailyUsageEnabled: Boolean = true, onDailyUsage: (Boolean) -> Unit = {}, onUpdates: () -> Unit = {},
    customCategoriesEnabled: Boolean = true, onCustomCategories: (Boolean) -> Unit = {},
    hidden: List<HiddenRelease> = emptyList(), onUnhide: (HiddenRelease) -> Unit = {},
    onAccessibility: () -> Unit = {}, messageNotifications: (@Composable () -> Unit)? = null) {
    var premiumOpen by rememberSaveable { mutableStateOf(false) }
    var managingHidden by rememberSaveable { mutableStateOf(false) }
    if (managingHidden && hidden.isNotEmpty()) {
        BackHandler { managingHidden = false }
        val sorted = remember(hidden) { Alphabetical.sorted(hidden, HiddenRelease::name) }
        Scaffold(topBar = { TopAppBar(title = { AppHeading(stringResource(R.string.hidden_releases), HeadingLevel.Page) },
            navigationIcon = { AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), { managingHidden = false }) }) }) { padding ->
            SettingsList(Modifier.padding(padding), topPadding = 32.dp) {
                items(sorted, key = { it.id }) { item ->
                    AppSurface(Modifier.fillMaxWidth().testTag("hidden-release-${item.id}"), shape = MaterialTheme.shapes.large) {
                        val label = item.author?.let { stringResource(R.string.hidden_book_author, item.name, it) } ?: item.name
                        SettingsRow(label, null, null, Modifier, leading = {
                            ReleaseArtwork(item.thumbnail, null, Modifier.size(40.dp).clip(MaterialTheme.shapes.small)
                                .testTag("filtered-artwork-${item.id}"),
                                contentScale = ContentScale.Crop, error = painterResource(R.drawable.ic_mobilism))
                        }) {
                            ExpressiveButton(onClick = {
                                if (hidden.size == 1) managingHidden = false
                                onUnhide(item)
                            }, compact = true, colors = ButtonDefaults.filledTonalButtonColors()) {
                                Text(stringResource(R.string.unhide_release))
                            }
                        }
                    }
                }
            }
        }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(developer.debridEnabled) { if (!developer.debridEnabled) premiumOpen = false }
    BackHandler(enabled = premiumOpen) { premiumOpen = false }
    if (premiumOpen && developer.debridEnabled) {
        PremiumSettingsScreen(state, repository, preferredHosts, onBack = { premiumOpen = false })
        return
    }
    Scaffold(topBar = {
        TopAppBar(title = { AppHeading(stringResource(R.string.settings_title), HeadingLevel.Page) }, navigationIcon = {
            AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack)
        })
    }) { insets ->
        SettingsList(Modifier.padding(insets), state = listState) {
            item("preferences-section") { SettingsSectionLabel(stringResource(R.string.settings_preferences)) }
            item("accessibility") {
                SettingsNavigationRow(stringResource(R.string.settings_accessibility), null, Icons.Outlined.AccessibilityNew, onAccessibility)
            }
            item("appearance") { SettingsNavigationRow(stringResource(R.string.appearance_title), null, Icons.Outlined.Palette, onAppearance) }
            item("language") { LanguageSetting() }
            messageNotifications?.let { setting -> item("message-notifications") { setting() } }
            item("content") { ContentVisibilitySetting(hideAdult, onHideAdult) }
            if (hidden.isNotEmpty()) item("hidden-releases") {
                SettingsNavigationRow(stringResource(R.string.hidden_releases), null, Icons.Outlined.FilterList) { managingHidden = true }
            }
            item("custom-categories") { CustomCategoriesSetting(customCategoriesEnabled, onCustomCategories) }
            item("downloads-section") { SettingsSectionLabel(stringResource(R.string.settings_downloads)) }
            item("downloads") { SettingsNavigationRow(stringResource(R.string.settings_downloads), stringResource(R.string.settings_downloads_summary),
                Icons.Outlined.Download, onDownloads) }
            if (developer.debridEnabled) item("premium") {
                SettingsNavigationRow(stringResource(R.string.settings_premium), stringResource(R.string.settings_premium_summary), Icons.Outlined.WorkspacePremium,
                    onClick = { premiumOpen = true })
            }
            item("privacy-section") { SettingsSectionLabel(stringResource(R.string.settings_privacy)) }
            item(key = "daily-usage") {
                SettingsToggleRow(stringResource(R.string.settings_usage), stringResource(R.string.settings_usage_summary), Icons.Outlined.Insights,
                    dailyUsageEnabled, onCheckedChange = onDailyUsage)
            }
            diagnostics?.let { logs -> item(key = "diagnostics") { DiagnosticLogsCard(logs) } }
            item("app-section") { SettingsSectionLabel(stringResource(R.string.settings_app)) }
            item(key = "app-updates") { AppUpdatesEntry(onUpdates) }
            if (developer.enabled) item(key = "developer") {
                SettingsNavigationRow(stringResource(R.string.settings_developer_options), stringResource(R.string.settings_developer_summary), Icons.Outlined.Code, onDeveloperOptions)
            }
            item(key = "about") {
                SettingsNavigationRow(stringResource(R.string.settings_about), stringResource(R.string.settings_version, org.mobilism.material.BuildConfig.VERSION_NAME),
                    Icons.Outlined.Info, onAbout)
            }
        }
    }
}

@Composable
internal fun CustomCategoriesSetting(enabled: Boolean, onChange: (Boolean) -> Unit) {
    SettingsToggleRow(stringResource(R.string.settings_custom_categories), null, Icons.Outlined.Category, enabled, onCheckedChange = onChange)
}

@Composable
internal fun ContentVisibilitySetting(hideAdult: Boolean, onHideAdult: (Boolean) -> Unit) {
    SettingsToggleRow(stringResource(R.string.settings_hide_adult), stringResource(R.string.settings_hide_adult_summary), Icons.Outlined.VisibilityOff,
        hideAdult, onCheckedChange = onHideAdult)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PremiumSettingsScreen(state: DebridState, repository: DebridRepository, preferredHosts: Set<String>, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { AppHeading(stringResource(R.string.settings_premium), HeadingLevel.Page) }, navigationIcon = {
            AppIconButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onBack)
        })
    }) { insets ->
        SettingsList(Modifier.padding(insets)) {
            item { SettingsSectionLabel(stringResource(R.string.premium_accounts)) }
            items(Alphabetical.sorted(state.accounts) { it.provider.label }
                .sortedBy { it.provider != DebridProvider.Mobilism }, key = { it.provider }) { account ->
                DebridAccountCard(account, repository, state, preferredHosts)
            }
        }
    }
}

@Composable
private fun DebridAccountCard(account: DebridAccount, repository: DebridRepository, debrid: DebridState, preferredHosts: Set<String>) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val theme = LocalAppTheme.current
    val username = remember { TextFieldState() }
    val credential = remember { TextFieldState() }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ScreenError?>(null) }
    var editing by rememberSaveable(account.provider, account.configured) { mutableStateOf(false) }
    val busy = working || account.busy
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        keyboard?.hide()
        focus.clearFocus()
        scope.launch {
            working = true
            error = null
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: org.mobilism.material.data.DebridException) { error = ScreenError(failure.message.orEmpty()) }
            catch (_: Exception) { error = ScreenError(resources.getString(R.string.premium_update_error)) }
            finally { working = false }
        }
    }
    AppSurface(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (account.configured) Icon(
                    if (account.validated) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                    if (account.validated) stringResource(R.string.premium_verified) else stringResource(R.string.premium_needs_verification),
                    tint = if (account.validated) theme.success else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                )
                Box(Modifier.weight(1f)) {
                    SettingsTitle(account.provider.label, style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    ))
                }
            }
            if (!account.configured && !editing) {
                SettingsSubtitle(stringResource(when (account.provider) {
                    DebridProvider.Mobilism -> R.string.premium_mobilism_description
                    DebridProvider.MegaDebrid -> R.string.premium_megadebrid_description
                    DebridProvider.RealDebrid -> R.string.premium_realdebrid_description
                    DebridProvider.TorBox -> R.string.premium_torbox_description
                    DebridProvider.DebridLink -> R.string.premium_debrid_link_description
                }))
                val connect = stringResource(if (account.provider.usesApiKey) R.string.premium_add_key else R.string.premium_login)
                val purchase = stringResource(R.string.premium_get)
                val connectLabel = stringResource(R.string.premium_provider_action, connect, account.provider.label)
                val purchaseLabel = stringResource(R.string.premium_provider_action, purchase, account.provider.label)
                val labelStyle = MaterialTheme.typography.labelMedium
                val buttonHeight = with(LocalDensity.current) { maxOf(36.dp, labelStyle.lineHeight.toDp() * 2 + 4.dp) }
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val actionModifier = Modifier.weight(1f).minimumInteractiveComponentSize().heightIn(max = buttonHeight)
                    val actionPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ExpressiveButton({ editing = true; error = null },
                        actionModifier.semantics { contentDescription = connectLabel }, enabled = !busy, compact = true,
                        minHeight = 36.dp, contentPadding = actionPadding,
                    ) { Text(connect, style = labelStyle) }
                    ExpressiveButton({
                        val url = when (account.provider) {
                            DebridProvider.Mobilism -> "https://mblservices.org/amember/signup"
                            DebridProvider.MegaDebrid -> "https://www.mega-debrid.eu/"
                            DebridProvider.RealDebrid -> BuildConfig.REAL_DEBRID_REFERRAL_LINK
                            DebridProvider.TorBox -> BuildConfig.TORBOX_REFERRAL_LINK
                            DebridProvider.DebridLink -> BuildConfig.DEBRID_LINK_REFERRAL_LINK
                        }
                        if (!openForumBrowser(context, url)) error = ScreenError(resources.getString(R.string.updates_no_browser))
                    }, actionModifier.semantics { contentDescription = purchaseLabel }, compact = true,
                        minHeight = 36.dp, contentPadding = actionPadding,
                        colors = ButtonDefaults.filledTonalButtonColors(),
                    ) { Text(purchase, style = labelStyle) }
                }
            } else if (editing) {
                val mobilism = account.provider == DebridProvider.Mobilism
                val service = if (mobilism) stringResource(R.string.mobilism_name) else account.provider.label
                val usesKey = account.provider.usesApiKey
                val fieldStyle = MaterialTheme.typography.bodyMedium
                val fieldHeight = with(LocalDensity.current) { maxOf(48.dp, fieldStyle.lineHeight.toDp() + 24.dp) }
                val fieldPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                if (!usesKey) {
                    SettingsSubtitle(stringResource(if (mobilism) R.string.premium_mobilism_summary else R.string.premium_other_summary))
                    OutlinedTextField(
                        state = username, inputTransformation = InputTransformation.maxLength(256),
                        label = { Text(stringResource(R.string.premium_username, service)) },
                        lineLimits = TextFieldLineLimits.SingleLine, enabled = !busy, textStyle = fieldStyle, contentPadding = fieldPadding,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().heightIn(max = fieldHeight).semantics { contentType = ContentType.Username },
                        shape = MaterialTheme.shapes.large,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedSecureTextField(
                        state = credential, inputTransformation = InputTransformation.maxLength(4096),
                        label = { Text(when {
                            usesKey -> stringResource(R.string.premium_api_key, service)
                            mobilism -> stringResource(R.string.premium_mobilism_password)
                            else -> stringResource(R.string.premium_password, service)
                        }) },
                        placeholder = if (usesKey) {{ Text(stringResource(R.string.premium_key_hint)) }} else null,
                        enabled = !busy, textObfuscationMode = TextObfuscationMode.Hidden,
                        textStyle = fieldStyle, contentPadding = fieldPadding,
                        modifier = Modifier.weight(1f).heightIn(max = fieldHeight).semantics { if (!usesKey) contentType = ContentType.Password },
                        shape = MaterialTheme.shapes.large,
                    )
                    FilledTonalIconButton(onClick = { perform {
                        when {
                            usesKey -> repository.saveKey(account.provider, credential.text.toString())
                            mobilism -> repository.connectMobilism(username.text.toString(), credential.text.toString())
                            else -> repository.connectMegaDebrid(username.text.toString(), credential.text.toString())
                        }
                        credential.clearText()
                        username.clearText()
                        editing = false
                    } }, modifier = Modifier.size(40.dp),
                        enabled = !busy && (if (usesKey) credential.text.isNotBlank() else username.text.isNotBlank() && credential.text.isNotEmpty()),
                    ) {
                        Icon(Icons.Outlined.Check, if (usesKey) stringResource(R.string.premium_verify_save)
                            else stringResource(R.string.premium_sign_in, account.provider.label))
                    }
                }
            }
            if (account.configured && !account.validated && account.provider == DebridProvider.MegaDebrid && !editing) {
                ExpressiveButton({ editing = true }, enabled = !busy, compact = true, minHeight = 40.dp) {
                    Text(stringResource(R.string.premium_sign_in_again), style = MaterialTheme.typography.labelMedium)
                }
            }
            if (account.configured) Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = { perform { repository.refresh(account.provider) } },
                    modifier = Modifier.size(40.dp), enabled = !busy,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Icon(Icons.Outlined.Refresh, stringResource(R.string.premium_refresh))
                }
                DebridHostMenu(account, debrid, preferredHosts, Modifier.weight(1f))
                FilledTonalIconButton(
                    onClick = { perform { repository.removeKey(account.provider); credential.clearText(); username.clearText(); editing = false } },
                    modifier = Modifier.size(40.dp), enabled = !busy,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.premium_remove))
                }
            }
            if (busy) LoadingState(stringResource(R.string.premium_checking), Modifier.fillMaxWidth())
            error?.let { ErrorPanel(it) }
            account.error?.let { ErrorPanel(ScreenError(it)) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DebridHostMenu(account: DebridAccount, debrid: DebridState, preferredHosts: Set<String>, modifier: Modifier = Modifier) {
    val count = remember(account.hosts) { account.hostNames.size }
    val catalog = stringResource(R.string.mobilism_name)
    var expanded by remember(account.provider) { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "host menu chevron",
    )
    val expansionLabel = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    Box(modifier, contentAlignment = Alignment.Center) {
        ExpressiveButton(
            { expanded = !expanded },
            Modifier.fillMaxWidth().semantics { stateDescription = expansionLabel },
            compact = true, minHeight = 40.dp,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            val countLabel = pluralStringResource(R.plurals.premium_mobilism_hosts, count, count, catalog)
            Text(countLabel, Modifier.weight(1f, fill = false),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.padding(start = 4.dp).size(20.dp).rotate(rotation))
        }
        if (expanded) Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            HostCatalogDialog(account, debrid, preferredHosts,
                title = stringResource(R.string.premium_supported_hosts, catalog),
                onDismiss = { expanded = false })
        }
    }
}

@Composable
private fun HostCatalogDialog(account: DebridAccount, debrid: DebridState, preferredHosts: Set<String>,
    title: String, onDismiss: () -> Unit) {
    val sites by produceState<List<List<SupportedHost>>?>(null, account.hosts, debrid, preferredHosts) {
        value = withContext(Dispatchers.Default) {
            HostOrder.sorted(account.postingHosts, preferredHosts, debrid, { it.domain }) { it.name }
                .groupBy { it.name }.values.toList()
        }
    }
    val providerHosts = remember(debrid.accounts) {
        debrid.accounts.filter { it.configured }.associate { it.provider.label to it.hostNames.toSet() }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(sites, query) {
        val term = query.trim()
        sites.orEmpty().filter { aliases -> aliases.first().name.contains(term, ignoreCase = true) ||
            aliases.any { it.domain.contains(term, ignoreCase = true) } }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Spacer(Modifier.matchParentSize().pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
        AppSurface(Modifier.width((maxWidth - 32.dp).coerceIn(0.dp, 560.dp)).height(minOf(540.dp, maxHeight * 0.85f)),
            color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary)
                    AppIconButton(Icons.Outlined.Close, stringResource(R.string.forum_comment_close), onDismiss)
                }
                AppSearchField(query, { query = it }, stringResource(R.string.premium_search_sites),
                    searchIcon = Icons.Outlined.Search, modifier = Modifier.padding(horizontal = 12.dp))
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (matches.isEmpty()) item {
                        val message = when {
                            sites == null || (account.busy && account.postingHosts.isEmpty()) -> R.string.premium_loading_hosts
                            account.postingHosts.isEmpty() -> R.string.premium_hosts_empty
                            else -> R.string.premium_no_matching_sites
                        }
                        Text(stringResource(message), Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    items(matches, key = { it.first().domain }) { aliases ->
                        val providers = providerHosts.filterValues { aliases.first().name in it }.keys
                        RoundedMenuItem(label = aliases.first().name, onClick = onDismiss, accent = MaterialTheme.colorScheme.primary,
                            supportLabel = providers.takeIf { it.isNotEmpty() }?.joinToString(" · "))
                    }
                }
            }
        }
    }
}
