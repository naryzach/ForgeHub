package com.naryzach.forgehub.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.storage.Accounts

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSwitcherModal(
    accounts: Accounts,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onSignOut: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        AccountList(accounts, onSelect, onAdd, onSignOut, Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp))
    }
}

/** All servers, for the sheet on the first screen and for the settings. */
@Composable
fun AccountList(
    accounts: Accounts,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onSignOut: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxWidth()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Servers",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onAdd) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add server")
                }
            }
        }
        items(accounts.all, key = { it.id }) { account ->
            AccountRow(account, isActive = account.id == accounts.active?.id, onSelect = { onSelect(account.id) }, onSignOut = { onSignOut(account.id) })
        }
    }
}
