package com.naryzach.forgehub.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.model.RepoSort
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.data.model.ServerAccount
import com.naryzach.forgehub.ui.components.AccountSwitcherModal
import com.naryzach.forgehub.ui.components.RepoCard
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.OffsetDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    activeAccount: ServerAccount,
    accounts: List<ServerAccount>,
    onRepoClick: (owner: String, repo: String, tab: Int) -> Unit,
    onSelectAccount: (ServerAccount) -> Unit,
    onAddNewAccount: () -> Unit,
    onDeleteAccount: (ServerAccount) -> Unit,
    onSettingsClick: () -> Unit
) {
    val client = remember(activeAccount) {
        ForgejoApiClient(activeAccount.cleanServerUrl, activeAccount.token)
    }

    var repos by remember(activeAccount) { mutableStateOf<List<Repository>>(emptyList()) }
    var searchQuery by remember(activeAccount) { mutableStateOf("") }
    var currentSort by remember { mutableStateOf(RepoSort.RECENTLY_UPDATED) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }

    var isLoading by remember(activeAccount) { mutableStateOf(true) }
    var errorMessage by remember(activeAccount) { mutableStateOf<String?>(null) }
    var filterType by remember(activeAccount) { mutableIntStateOf(0) } // 0 = All, 1 = Sources, 2 = Forks

    val scope = rememberCoroutineScope()
    var loadJob by remember { mutableStateOf<Job?>(null) }

    fun loadRepos() {
        loadJob?.cancel()
        isLoading = true
        errorMessage = null
        val targetClient = client
        val query = searchQuery
        loadJob = scope.launch {
            val result = if (query.isBlank()) {
                targetClient.getAllUserRepos()
            } else {
                targetClient.searchRepos(query)
            }

            result.onSuccess { list ->
                repos = list
                isLoading = false
            }.onFailure { ex ->
                errorMessage = ex.localizedMessage ?: "Failed to load repositories"
                isLoading = false
            }
        }
    }

    LaunchedEffect(activeAccount, searchQuery) {
        loadRepos()
    }

    // Chronologically & logically accurate sorting
    val filteredAndSortedRepos = remember(repos, filterType, currentSort, searchQuery) {
        val filtered = when (filterType) {
            1 -> repos.filter { !it.fork }
            2 -> repos.filter { it.fork }
            else -> repos
        }

        when (currentSort) {
            RepoSort.RECENTLY_UPDATED -> filtered.sortedWith(
                compareByDescending<Repository> {
                    val updated = parseIsoDateToEpoch(it.updatedAt)
                    if (updated > 0L) updated else parseIsoDateToEpoch(it.createdAt)
                }.thenBy { it.name.lowercase() }
            )
            RepoSort.NAME_ASC -> filtered.sortedBy { it.name.lowercase() }
            RepoSort.NAME_DESC -> filtered.sortedByDescending { it.name.lowercase() }
            RepoSort.NEWEST -> filtered.sortedWith(
                compareByDescending<Repository> { parseIsoDateToEpoch(it.createdAt) }
                    .thenBy { it.name.lowercase() }
            )
            RepoSort.OLDEST -> filtered.sortedWith(
                compareBy<Repository> {
                    val created = parseIsoDateToEpoch(it.createdAt)
                    if (created > 0L) created else Long.MAX_VALUE
                }.thenBy { it.name.lowercase() }
            )
            RepoSort.MOST_STARS -> filtered.sortedWith(
                compareByDescending<Repository> { it.starsCount }
                    .thenBy { it.name.lowercase() }
            )
            RepoSort.MOST_RELEASES -> filtered.sortedWith(
                compareByDescending<Repository> { it.releaseCount }
                    .thenBy { it.name.lowercase() }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.clickable { showAccountSheet = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Dns,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = activeAccount.hostDisplayName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "@${activeAccount.username}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Switch server",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { loadRepos() }) {
                        Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = onSettingsClick) {
                        Icon(imageVector = Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // 1. Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search repositories...") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(imageVector = Icons.Default.Clear, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp),
                shape = RoundedCornerShape(12.dp)
            )

            // 2. Filter Pills Row (Independent & scrollable)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filterType == 0,
                    onClick = { filterType = 0 },
                    label = { Text("All (${repos.size})") }
                )
                FilterChip(
                    selected = filterType == 1,
                    onClick = { filterType = 1 },
                    label = { Text("Sources (${repos.count { !it.fork }})") }
                )
                FilterChip(
                    selected = filterType == 2,
                    onClick = { filterType = 2 },
                    label = { Text("Forks (${repos.count { it.fork }})") }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 3. Status Bar: Repo Count (Left) + Sort Selector (Right) - NEVER SQUISHED!
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "${filteredAndSortedRepos.size} repositories",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )

                // Sort Dropdown Box
                Box {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showSortMenu = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Sort",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = currentSort.displayName,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        RepoSort.values().forEach { sort ->
                            DropdownMenuItem(
                                leadingIcon = {
                                    if (sort == currentSort) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.size(16.dp))
                                    }
                                },
                                text = {
                                    Text(
                                        text = sort.displayName,
                                        fontWeight = if (sort == currentSort) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sort == currentSort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    currentSort = sort
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (isLoading && repos.isNotEmpty()) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                )
            }

            if (errorMessage != null && repos.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = errorMessage ?: "Refresh failed",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { loadRepos() }) {
                            Text("Retry")
                        }
                    }
                }
            }

            // 4. Repositories List or Loading/Error States
            when {
                isLoading && repos.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null && repos.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = errorMessage ?: "Error loading repositories", color = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = { loadRepos() }) { Text("Retry") }
                        }
                    }
                }
                filteredAndSortedRepos.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (searchQuery.isNotEmpty()) "No repositories match \"$searchQuery\"" else "No repositories found",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredAndSortedRepos, key = { it.id }) { repo ->
                            val owner = repo.owner?.login ?: activeAccount.username
                            RepoCard(
                                repo = repo,
                                onClick = { onRepoClick(owner, repo.name, 0) }, // Tab 0 = README / Overview
                                onReleasesClick = { onRepoClick(owner, repo.name, 1) } // Tab 1 = Releases
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAccountSheet) {
        AccountSwitcherModal(
            accounts = accounts,
            activeAccount = activeAccount,
            onSelectAccount = { acc ->
                onSelectAccount(acc)
                showAccountSheet = false
            },
            onAddNewAccount = {
                showAccountSheet = false
                onAddNewAccount()
            },
            onDeleteAccount = { acc ->
                onDeleteAccount(acc)
            },
            onDismiss = { showAccountSheet = false }
        )
    }
}

// Robust date parser supporting RFC3339, ISO 8601, timezone offsets, UTC 'Z', and local formats
private fun parseIsoDateToEpoch(iso: String?): Long {
    if (iso.isNullOrBlank()) return 0L
    val trimmed = iso.trim()
    
    // 1. Try OffsetDateTime (RFC3339 with timezone offset like +00:00 or -07:00 or Z)
    try {
        return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
    } catch (_: Exception) {}

    // 2. Try Instant (UTC with Z)
    try {
        return Instant.parse(trimmed).toEpochMilli()
    } catch (_: Exception) {}

    // 3. Try LocalDateTime (without zone offset, treat as UTC)
    try {
        val clean = trimmed.replace(" ", "T")
        return java.time.LocalDateTime.parse(clean).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
    } catch (_: Exception) {}

    // 4. Try ZonedDateTime
    try {
        return java.time.ZonedDateTime.parse(trimmed).toInstant().toEpochMilli()
    } catch (_: Exception) {}

    // 5. Fallback with SimpleDateFormat for legacy or non-standard date strings
    val patterns = arrayOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd"
    )
    for (pattern in patterns) {
        try {
            val sdf = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
            sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
            val date = sdf.parse(trimmed)
            if (date != null) return date.time
        } catch (_: Exception) {}
    }

    return 0L
}
