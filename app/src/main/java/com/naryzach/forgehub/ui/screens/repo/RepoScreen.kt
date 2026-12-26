package com.naryzach.forgehub.ui.screens.repo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.downloader.AssetDownloader
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.Load
import com.naryzach.forgehub.ui.PagedList
import com.naryzach.forgehub.ui.components.Busy
import com.naryzach.forgehub.ui.components.ErrorCard
import com.naryzach.forgehub.ui.components.Message

enum class RepoTab { README, RELEASES, CODE, ISSUES, PULLS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoScreen(viewModel: RepoViewModel, host: String, firstTab: RepoTab, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(firstTab) }
    val tabs = rememberSaveableStateHolder()
    // Back leaves the file, then the folder, and only then the repository.
    BackHandler(enabled = tab == RepoTab.CODE && (viewModel.fileEntry != null || viewModel.path.isNotEmpty())) { viewModel.up() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = viewModel.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${viewModel.owner} • $host",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) { Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh") }
                    viewModel.repository?.let { RepoMenu(viewModel, it) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (val repo = viewModel.repo) {
                is Load.Busy -> Busy()
                is Load.Failed -> Message(repo.message, onRetry = viewModel::refresh)
                is Load.Done -> {
                    Tabs(repo.value, tab, onSelect = { tab = it })
                    tabs.SaveableStateProvider(tab) {
                        Column {
                            when (tab) {
                                RepoTab.README -> OverviewTab(viewModel, repo.value, onShowReleases = { tab = RepoTab.RELEASES })
                                RepoTab.RELEASES -> ReleasesTab(viewModel, repo.value)
                                RepoTab.CODE -> CodeTab(viewModel, repo.value)
                                RepoTab.ISSUES -> IssuesTab(viewModel, repo.value)
                                RepoTab.PULLS -> PullsTab(viewModel, repo.value)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tabs(repo: Repository, selected: RepoTab, onSelect: (RepoTab) -> Unit) {
    fun title(name: String, n: Int) = if (n > 0) "$name ($n)" else name
    PrimaryScrollableTabRow(
        selectedTabIndex = selected.ordinal,
        containerColor = MaterialTheme.colorScheme.background,
        edgePadding = 8.dp
    ) {
        RepoTab.entries.forEach { tab ->
            Tab(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = {
                    Text(
                        text = when (tab) {
                            RepoTab.README -> "README"
                            RepoTab.RELEASES -> title("Releases", repo.releaseCount)
                            RepoTab.CODE -> "Code"
                            RepoTab.ISSUES -> title("Issues", repo.openIssuesCount)
                            RepoTab.PULLS -> title("Pull requests", repo.openPrCount)
                        },
                        maxLines = 1
                    )
                }
            )
        }
    }
}

@Composable
private fun RepoMenu(viewModel: RepoViewModel, repo: Repository) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val branch = viewModel.branch ?: repo.defaultBranch
    var isOpen by remember { mutableStateOf(false) }

    @Composable
    fun Entry(text: String, icon: ImageVector, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(imageVector = icon, contentDescription = null) },
        onClick = {
            isOpen = false
            onClick()
        }
    )

    Box {
        IconButton(onClick = { isOpen = true }) { Icon(imageVector = Icons.Default.MoreVert, contentDescription = "More") }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            Entry("Open in the browser", Icons.Default.OpenInBrowser) { uriHandler.openUri(viewModel.webUrl(repo.htmlUrl)) }
            Entry("Copy the clone address", Icons.Outlined.ContentCopy) {
                val address = repo.cloneUrl.ifBlank { viewModel.webUrl(repo.htmlUrl) + ".git" }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Clone address", address))
                // Newer versions of Android show themselves what was copied.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied $address", Toast.LENGTH_SHORT).show()
            }
            if (!repo.empty) {
                Entry("Download $branch as ZIP", Icons.Default.Download) {
                    viewModel.client.archiveUrl(viewModel.owner, viewModel.name, branch)?.let { download(context, viewModel, it, "${viewModel.name}-$branch.zip") }
                }
            }
        }
    }
}

/** A link to a file on the user's server, whatever address the server gave it. */
fun download(context: Context, viewModel: RepoViewModel, link: String, fileName: String) {
    val url = viewModel.webUrl(link)
    AssetDownloader.download(context, url, fileName, viewModel.name, viewModel.client.tokenFor(url))
}

@Composable
fun BranchMenu(viewModel: RepoViewModel, modifier: Modifier = Modifier) {
    val branch = viewModel.branch ?: return
    var isOpen by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AssistChip(
            onClick = { isOpen = true },
            label = { Text(text = branch, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp)) },
            trailingIcon = { Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = "Change the branch", modifier = Modifier.size(18.dp)) }
        )
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            viewModel.branches.ifEmpty { listOf(branch) }.forEach { name ->
                DropdownMenuItem(
                    text = { Text(name) },
                    leadingIcon = {
                        if (name == branch) Icon(imageVector = Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                    },
                    onClick = {
                        isOpen = false
                        if (name != branch) viewModel.showBranch(name)
                    }
                )
            }
        }
    }
}

/** Reads the next part of the list as soon as its end comes into view. */
@Composable
fun <T> PagedColumn(list: PagedList<T>, key: (T) -> Any, nothing: String, spacing: Int, row: @Composable (T) -> Unit) {
    LaunchedEffect(list, list.items == null) { if (list.error == null) list.loadOnce() }
    val items = list.items
    val error = list.error
    when {
        items == null && error != null -> Message(error, onRetry = list::loadOnce)
        items == null -> Busy()
        items.isEmpty() && error == null -> Message(nothing)
        else -> LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(spacing.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(items, key = key) { row(it) }
            when {
                error != null -> item { ErrorCard(error, onRetry = if (list.hasMore) list::loadMore else list::refresh) }
                list.hasMore -> item {
                    LaunchedEffect(items.size, list.isLoading) { list.loadMore() }
                    Busy(Modifier.fillMaxWidth().padding(16.dp))
                }
            }
        }
    }
}

@Composable
fun StateChips(selected: String, onSelect: (String) -> Unit) {
    Row(modifier = Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = selected == "open", onClick = { onSelect("open") }, label = { Text("Open") })
        FilterChip(selected = selected == "closed", onClick = { onSelect("closed") }, label = { Text("Closed") })
    }
}
