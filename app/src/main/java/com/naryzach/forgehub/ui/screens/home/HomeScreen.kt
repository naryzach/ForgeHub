package com.naryzach.forgehub.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.naryzach.forgehub.data.model.RepoSort
import com.naryzach.forgehub.data.model.ServerAccount
import com.naryzach.forgehub.data.storage.Accounts
import com.naryzach.forgehub.ui.components.*
import com.naryzach.forgehub.ui.count

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    account: ServerAccount,
    accounts: Accounts,
    onRepoClick: (owner: String, repo: String, releases: Boolean) -> Unit,
    onSelectAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onSignInAgain: () -> Unit,
    onSignOut: (String) -> Unit,
    onSettingsClick: () -> Unit
) {
    var showAccounts by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshIfOld()
        onPauseOrDispose { }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { AccountButton(account, onClick = { showAccounts = true }) },
                actions = {
                    IconButton(onClick = viewModel::refresh) { Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh") }
                    IconButton(onClick = onSettingsClick) { Icon(imageVector = Icons.Default.Settings, contentDescription = "Settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = viewModel.query,
                onValueChange = viewModel::search,
                placeholder = { Text("Search on this server") },
                leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (viewModel.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.search("") }) { Icon(imageVector = Icons.Default.Clear, contentDescription = "Clear the search") }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)
            )
            val repos = viewModel.repos
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RepoFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = viewModel.filter == filter,
                        onClick = { viewModel.filter = filter },
                        label = { Text(if (repos == null) filter.label else "${filter.label} (${repos.count(filter.accepts)})") }
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (repos == null) "" else count(viewModel.shown.size, "repository", "repositories"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                SortMenu(viewModel.sort, onSelect = { viewModel.sort = it })
            }
            if (viewModel.isLoading && repos != null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
            }

            val error = viewModel.error
            val action = if (viewModel.needsSignIn) "Sign in" else "Try again"
            val onAction: () -> Unit = if (viewModel.needsSignIn) onSignInAgain else viewModel::refresh
            when {
                repos == null && error != null -> Message(error, action = action, onRetry = onAction)
                repos == null -> Busy()
                else -> {
                    if (error != null) ErrorCard(error, Modifier.padding(bottom = 8.dp), action, onAction)
                    if (viewModel.shown.isEmpty()) {
                        Message(
                            when {
                                repos.isNotEmpty() -> "No ${viewModel.filter.label.lowercase()} here"
                                viewModel.query.isNotBlank() -> "Nothing on ${account.hostDisplayName} fits \"${viewModel.query.trim()}\""
                                else -> "You have no repositories on ${account.hostDisplayName} yet"
                            }
                        )
                    } else {
                        Repos(viewModel, account, onRepoClick)
                    }
                }
            }
        }
    }

    if (showAccounts) {
        AccountSwitcherModal(
            accounts = accounts,
            onSelect = { showAccounts = false; onSelectAccount(it) },
            onAdd = { showAccounts = false; onAddAccount() },
            onSignOut = { showAccounts = false; onSignOut(it) },
            onDismiss = { showAccounts = false }
        )
    }
}

@Composable
private fun Repos(viewModel: HomeViewModel, account: ServerAccount, onRepoClick: (String, String, Boolean) -> Unit) {
    val listState = rememberLazyListState()
    // Another order or question starts at the top. Coming back from a repository does not.
    val question = listOf(viewModel.sort, viewModel.filter, viewModel.query)
    var shownQuestion by remember { mutableStateOf(question) }
    LaunchedEffect(question) {
        if (question != shownQuestion) listState.scrollToItem(0)
        shownQuestion = question
    }
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(viewModel.shown, key = { it.id }) { repo ->
            val owner = repo.owner?.login ?: account.username
            RepoCard(
                repo = repo,
                isForeign = !owner.equals(account.username, ignoreCase = true),
                onClick = { onRepoClick(owner, repo.name, false) },
                onReleasesClick = { onRepoClick(owner, repo.name, true) }
            )
        }
    }
}

@Composable
private fun AccountButton(account: ServerAccount, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Icon(imageVector = Icons.Default.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Column(modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp, end = 4.dp)) {
                Text(
                    text = account.hostDisplayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "@${account.username}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = "Change the server", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun SortMenu(sort: RepoSort, onSelect: (RepoSort) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { isOpen = true }) {
            Icon(imageVector = Icons.AutoMirrored.Filled.Sort, contentDescription = "Order", modifier = Modifier.size(16.dp))
            Text(text = sort.displayName, modifier = Modifier.padding(start = 6.dp))
            Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            RepoSort.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.displayName) },
                    leadingIcon = {
                        if (choice == sort) Icon(imageVector = Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                    },
                    onClick = {
                        isOpen = false
                        onSelect(choice)
                    }
                )
            }
        }
    }
}
