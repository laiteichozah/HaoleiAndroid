package org.marareih.haolei.ui.lists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import org.marareih.haolei.data.local.WordListSummary

/**
 * Bottom sheet for putting one word into any number of lists. Each tick is saved immediately; there is no
 * "apply" step to forget. [onCreate] returns an error message or null, like [ListNameDialog].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToListSheet(
    word: String,
    lists: List<WordListSummary>,
    memberOf: Set<Long>,
    onSetMember: (listId: Long, member: Boolean) -> Unit,
    onCreate: suspend (name: String) -> String?,
    onDismiss: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        ListNameDialog(
            title = "New list",
            confirmLabel = "Create and add",
            onConfirm = onCreate,
            onDismiss = { creating = false },
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Text(
            "Add “$word” to…",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
        )
        LazyColumn(modifier = Modifier.navigationBarsPadding()) {
            item(key = "new") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { creating = true }.padding(horizontal = 24.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("New list…", modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.primary)
                }
            }
            if (lists.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "You have no lists yet. Create one to start collecting words.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
            items(lists, key = { it.id }) { list ->
                val member = list.id in memberOf
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Checkbox) { onSetMember(list.id, !member) }
                        .padding(horizontal = 24.dp, vertical = 6.dp),
                ) {
                    Checkbox(checked = member, onCheckedChange = null)
                    Text(list.name, modifier = Modifier.padding(start = 16.dp).weight(1f))
                    Text(
                        if (list.itemCount == 1) "1 word" else "${list.itemCount} words",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
