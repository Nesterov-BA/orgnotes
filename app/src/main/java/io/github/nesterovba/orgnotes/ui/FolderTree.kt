package io.github.nesterovba.orgnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.nesterovba.orgnotes.R
import io.github.nesterovba.orgnotes.session.FolderScreenState
import io.github.nesterovba.orgnotes.session.TreeEntry
import io.github.nesterovba.orgnotes.session.TreeRow

@Composable
internal fun FolderTree(
    state: FolderScreenState,
    listState: LazyListState,
    toggle: (String) -> Unit,
    open: (TreeEntry) -> Unit,
    retry: (String?) -> Unit,
    header: @Composable () -> Unit,
) {
    LazyColumn(state = listState) {
        item { header() }
        if (state.expansionSaveFailed) {
            item { Text(stringResource(R.string.expansion_error), Modifier.padding(16.dp)) }
        }
        if (state.rows.isNotEmpty()) item { HorizontalDivider(Modifier.padding(horizontal = 16.dp)) }
        items(state.rows, key = { row ->
            when (row) {
                is TreeRow.Item -> row.entry.id
                is TreeRow.Status -> "status-${row.parent}"
            }
        }) { row ->
            val start = (12 + 16 * row.depth.coerceAtMost(8)).dp
            when (row) {
                is TreeRow.Item -> EntryRow(row, start, toggle, open)
                is TreeRow.Status -> StatusRow(row, start, retry)
            }
        }
    }
}

@Composable
private fun EntryRow(row: TreeRow.Item, start: Dp, toggle: (String) -> Unit, open: (TreeEntry) -> Unit) {
    val folder = row.entry.isDirectory
    val action = if (folder) {
        val description = stringResource(if (row.expanded) R.string.expanded else R.string.collapsed)
        Modifier.clickable(role = Role.Button) { toggle(row.entry.id) }
            .semantics { stateDescription = description }
    } else Modifier.clickable(role = Role.Button) { open(row.entry) }
    Row(
        Modifier.fillMaxWidth().then(action).heightIn(min = 48.dp)
            .padding(start = start, end = 16.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (folder) {
            val angle = when {
                row.expanded -> 90f
                LocalLayoutDirection.current == LayoutDirection.Rtl -> 180f
                else -> 0f
            }
            Icon(painterResource(R.drawable.ic_chevron), null, Modifier.rotate(angle))
        } else Spacer(Modifier.width(18.dp))
        Icon(
            painterResource(if (folder) R.drawable.ic_folder else R.drawable.ic_note),
            contentDescription = null,
            tint = if (folder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        )
        Text(row.entry.name, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun StatusRow(row: TreeRow.Status, start: Dp, retry: (String?) -> Unit) {
    Row(
        Modifier.padding(start = start + 26.dp, end = 12.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (row.kind) {
            TreeRow.Kind.LOADING -> Text(stringResource(R.string.loading_folder))
            TreeRow.Kind.EMPTY -> Text(stringResource(R.string.empty_folder))
            TreeRow.Kind.ERROR -> {
                Text(stringResource(R.string.list_error), Modifier.weight(1f))
                TextButton(onClick = { retry(row.parent) }) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}
