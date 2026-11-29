package org.mobilism.material.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*

@Composable
internal fun AppListFilterMenu(
    @StringRes label: Int, summary: String, options: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalIconButton(onClick = { open = true }, modifier = Modifier.semantics { stateDescription = summary }) {
            Icon(Icons.Outlined.FilterList, stringResource(label))
        }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            options { open = false }
        }
    }
}

@Composable
internal fun AppListFilterOption(@StringRes label: Int, chosen: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = onClick,
        leadingIcon = { RadioButton(selected = chosen, onClick = null) },
        modifier = Modifier.semantics { selected = chosen; role = Role.RadioButton })
}
