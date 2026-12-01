package com.naryzach.forgehub.ui.screens.repo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ForkRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.downloader.AssetDownloader
import com.naryzach.forgehub.data.model.*
import com.naryzach.forgehub.ui.components.MarkdownView
import com.naryzach.forgehub.ui.components.ReleaseCard
import com.naryzach.forgehub.ui.theme.GitHubDarkGreen
import com.naryzach.forgehub.ui.theme.GitHubDarkPurple
import com.naryzach.forgehub.ui.theme.GitHubDarkRed
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoDetailScreen(
    owner: String,
    repoName: String,
    initialTab: Int = 0,
    serverAccount: ServerAccount,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(serverAccount) {
        ForgejoApiClient(serverAccount.cleanServerUrl, serverAccount.token)
    }

    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var repo by remember { mutableStateOf<Repository?>(null) }
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var currentBranch by remember { mutableStateOf("main") }

    // README State
    var readmeContent by remember { mutableStateOf<String?>(null) }
    var readmeFileName by remember { mutableStateOf("README.md") }
    var isLoadingReadme by remember { mutableStateOf(true) }

    // Releases State
    var releases by remember { mutableStateOf<List<Release>>(emptyList()) }
    var isLoadingReleases by remember { mutableStateOf(false) }
    var releasesError by remember { mutableStateOf<String?>(null) }

    // Issues State
    var issues by remember { mutableStateOf<List<Issue>>(emptyList()) }
    var isLoadingIssues by remember { mutableStateOf(false) }
    var issueStateFilter by remember { mutableStateOf("open") }

    // Pull Requests State
    var pulls by remember { mutableStateOf<List<PullRequest>>(emptyList()) }
    var isLoadingPulls by remember { mutableStateOf(false) }
    var pullStateFilter by remember { mutableStateOf("open") }

    // Code & Commits State
    var currentPath by remember { mutableStateOf("") }
    var fileEntries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var folderReadme by remember { mutableStateOf<ReadmeResult?>(null) }
    var isLoadingFolderReadme by remember { mutableStateOf(false) }
    var dirLoadJob by remember { mutableStateOf<Job?>(null) }
    var commits by remember { mutableStateOf<List<CommitSummary>>(emptyList()) }
    var showCommitsView by remember { mutableStateOf(false) }
    var activeFileContent by remember { mutableStateOf<String?>(null) }
    var activeFileName by remember { mutableStateOf<String?>(null) }
    var showRawMarkdownFile by remember { mutableStateOf(false) }
    var isLoadingCode by remember { mutableStateOf(false) }

    fun loadReadme() {
        isLoadingReadme = true
        scope.launch {
            client.getReadmeInDirectory(owner, repoName, "", currentBranch).onSuccess { result ->
                readmeContent = result.content
                readmeFileName = result.fileName
                isLoadingReadme = false
            }.onFailure {
                readmeContent = null
                readmeFileName = "README.md"
                isLoadingReadme = false
            }
        }
    }

    fun loadReleases() {
        isLoadingReleases = true
        releasesError = null
        scope.launch {
            client.getReleases(owner, repoName).onSuccess { list ->
                releases = list
                isLoadingReleases = false
            }.onFailure { ex ->
                releasesError = ex.localizedMessage ?: "Failed to load releases"
                isLoadingReleases = false
            }
        }
    }

    fun loadIssues() {
        isLoadingIssues = true
        scope.launch {
            client.getIssues(owner, repoName, issueStateFilter).onSuccess {
                issues = it
                isLoadingIssues = false
            }.onFailure {
                isLoadingIssues = false
            }
        }
    }

    fun loadPulls() {
        isLoadingPulls = true
        scope.launch {
            client.getPullRequests(owner, repoName, pullStateFilter).onSuccess {
                pulls = it
                isLoadingPulls = false
            }.onFailure {
                isLoadingPulls = false
            }
        }
    }

    fun loadDirectory(path: String = currentPath) {
        dirLoadJob?.cancel()
        isLoadingCode = true
        activeFileContent = null
        activeFileName = null
        showRawMarkdownFile = false
        folderReadme = null
        isLoadingFolderReadme = false

        dirLoadJob = scope.launch {
            client.getDirectoryContents(owner, repoName, path, currentBranch).onSuccess { entries ->
                val sorted = entries.sortedWith(
                    compareBy({ entry -> if (entry.type == "dir") 0 else 1 }, { entry -> entry.name.lowercase() })
                )
                fileEntries = sorted
                isLoadingCode = false

                val hasReadme = sorted.any { entry ->
                    entry.type == "file" && (
                        entry.name.equals("readme.md", ignoreCase = true) ||
                        entry.name.equals("readme.markdown", ignoreCase = true) ||
                        entry.name.equals("readme.mkd", ignoreCase = true) ||
                        entry.name.equals("readme.txt", ignoreCase = true) ||
                        entry.name.equals("readme", ignoreCase = true)
                    )
                }
                if (hasReadme) {
                    isLoadingFolderReadme = true
                    client.getReadmeInDirectory(owner, repoName, path, currentBranch, entries = sorted)
                        .onSuccess { readme ->
                            folderReadme = readme
                            isLoadingFolderReadme = false
                        }
                        .onFailure {
                            folderReadme = null
                            isLoadingFolderReadme = false
                        }
                }
            }.onFailure {
                isLoadingCode = false
            }
        }
    }

    fun loadCommits() {
        scope.launch {
            client.getCommits(owner, repoName, currentBranch).onSuccess {
                commits = it
            }
        }
    }

    LaunchedEffect(owner, repoName) {
        client.getRepo(owner, repoName).onSuccess {
            repo = it
            currentBranch = it.defaultBranch
            loadReadme()
        }
        client.getBranches(owner, repoName).onSuccess {
            branches = it
        }
        loadReleases()
    }

    LaunchedEffect(selectedTab) {
        when (selectedTab) {
            0 -> if (readmeContent == null && !isLoadingReadme) loadReadme()
            1 -> if (releases.isEmpty()) loadReleases()
            2 -> {
                if (fileEntries.isEmpty()) loadDirectory()
                if (commits.isEmpty()) loadCommits()
            }
            3 -> loadIssues()
            4 -> loadPulls()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = repoName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$owner • ${serverAccount.hostDisplayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // Clone URL copy button
                    IconButton(onClick = {
                        val cloneUrl = repo?.htmlUrl ?: "${serverAccount.cleanServerUrl}/$owner/$repoName"
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Clone URL", cloneUrl))
                        Toast.makeText(context, "Copied repository URL", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(imageVector = Icons.Outlined.ContentCopy, contentDescription = "Copy Clone URL")
                    }

                    // Download ZIP
                    IconButton(onClick = {
                        val zipUrl = client.getArchiveDownloadUrl(owner, repoName, currentBranch)
                        val dummyAsset = ReleaseAsset(
                            name = "$repoName-$currentBranch.zip",
                            browserDownloadUrl = zipUrl
                        )
                        AssetDownloader.downloadAsset(context, dummyAsset, repoName, serverAccount.token, serverAccount.serverUrl)
                    }) {
                        Icon(imageVector = Icons.Default.Download, contentDescription = "Download ZIP Archive")
                    }

                    // Open in Browser
                    IconButton(onClick = {
                        val browserUrl = repo?.htmlUrl ?: "${serverAccount.cleanServerUrl}/$owner/$repoName"
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(browserUrl)))
                    }) {
                        Icon(imageVector = Icons.Default.OpenInBrowser, contentDescription = "Open in browser")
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
        ) {
            // Tabs Row: README FIRST, then Releases, Code, Issues, Pull Requests
            val releaseTitle = if (releases.isNotEmpty()) "Releases (${releases.size})" else "Releases"
            val issuesTitle = if (issues.isNotEmpty()) "Issues (${issues.size})" else "Issues"
            val pullsTitle = if (pulls.isNotEmpty()) "PRs (${pulls.size})" else "PRs"
            val tabs = listOf("README", releaseTitle, "Code", issuesTitle, pullsTitle)
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
                edgePadding = 16.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Medium
                                )
                            )
                        }
                    )
                }
            }

            // Tab Content
            when (selectedTab) {
                // Tab 0: README & OVERVIEW (Default)
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Repository Header & Stats
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = CardDefaults.outlinedCardBorder(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                if (!repo?.description.isNullOrBlank()) {
                                    Text(
                                        text = repo?.description ?: "",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                            lineHeight = 20.sp
                                        )
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(imageVector = Icons.Default.Star, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(text = "${repo?.starsCount ?: 0} stars", style = MaterialTheme.typography.labelSmall)
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(imageVector = Icons.Outlined.ForkRight, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(text = "${repo?.forksCount ?: 0} forks", style = MaterialTheme.typography.labelSmall)
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = "Branch: $currentBranch",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Latest Release Callout Banner (if available)
                        val latestRelease = releases.firstOrNull { !it.draft && !it.prerelease }
                        if (latestRelease != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                border = CardDefaults.outlinedCardBorder(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedTab = 1 } // Jump to Releases
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(
                                            imageVector = Icons.Default.NewReleases,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = "Latest: ${latestRelease.name?.ifBlank { latestRelease.tagName } ?: latestRelease.tagName}",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                                )
                                            }
                                            Text(
                                                text = "${latestRelease.assets.size} build assets available (APKs, archives)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = "View Releases",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        // README Rendered Card
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = CardDefaults.outlinedCardBorder(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = readmeFileName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Spacer(modifier = Modifier.height(12.dp))

                                when {
                                    isLoadingReadme -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(120.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator()
                                        }
                                    }
                                    !readmeContent.isNullOrBlank() -> {
                                        MarkdownView(
                                            markdown = readmeContent ?: "",
                                            apiClient = client,
                                            serverBaseUrl = serverAccount.cleanServerUrl,
                                            repoHtmlUrl = repo?.htmlUrl ?: "",
                                            owner = owner,
                                            repoName = repoName,
                                            branch = currentBranch,
                                            directoryPath = "",
                                            fileName = readmeFileName
                                        )
                                    }
                                    else -> {
                                        Text(
                                            text = "No README found in this repository.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(vertical = 16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Tab 1: RELEASES
                1 -> {
                    when {
                        isLoadingReleases -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        releasesError != null -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(text = releasesError ?: "", color = MaterialTheme.colorScheme.error)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Button(onClick = { loadReleases() }) { Text("Retry") }
                                }
                            }
                        }
                        releases.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "No releases found for this repository.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(releases, key = { it.id }) { release ->
                                    val isLatest = release.id == releases.firstOrNull { !it.draft && !it.prerelease }?.id
                                    ReleaseCard(
                                        release = release,
                                        isLatest = isLatest,
                                        onDownloadAsset = { asset ->
                                            AssetDownloader.downloadAsset(
                                                context = context,
                                                asset = asset,
                                                repoName = repoName,
                                                token = serverAccount.token,
                                                serverUrl = serverAccount.serverUrl
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Tab 2: CODE & COMMITS
                2 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Toggle between Files and Commits
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !showCommitsView,
                                onClick = { showCommitsView = false },
                                label = { Text("Files") }
                            )
                            FilterChip(
                                selected = showCommitsView,
                                onClick = { showCommitsView = true },
                                label = { Text("Commits (${commits.size})") }
                            )
                        }

                        if (showCommitsView) {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(commits, key = { it.sha }) { commitItem ->
                                    Card(
                                        shape = RoundedCornerShape(8.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        border = CardDefaults.outlinedCardBorder(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = commitItem.commit?.message?.lines()?.firstOrNull() ?: "",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant
                                                ) {
                                                    Text(
                                                        text = commitItem.sha.take(7),
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "${commitItem.commit?.author?.name ?: "author"} • ${commitItem.commit?.author?.date?.take(10) ?: ""}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // File tree
                            val isActiveFileMarkdown = activeFileName?.let { name ->
                                name.endsWith(".md", ignoreCase = true) ||
                                    name.endsWith(".markdown", ignoreCase = true) ||
                                    name.endsWith(".mkd", ignoreCase = true)
                            } == true

                            if (currentPath.isNotEmpty() || activeFileContent != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (activeFileContent != null) {
                                                activeFileContent = null
                                                activeFileName = null
                                                showRawMarkdownFile = false
                                            } else {
                                                val parent = currentPath.substringBeforeLast('/', "")
                                                currentPath = parent
                                                loadDirectory(parent)
                                            }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Up folder")
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    val breadcrumbText = when {
                                        activeFileName != null && currentPath.isNotEmpty() -> "$currentPath/$activeFileName"
                                        activeFileName != null -> activeFileName ?: ""
                                        else -> currentPath.ifEmpty { "root" }
                                    }
                                    Text(
                                        text = breadcrumbText,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (activeFileContent != null && isActiveFileMarkdown) {
                                        TextButton(
                                            onClick = { showRawMarkdownFile = !showRawMarkdownFile },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text(
                                                text = if (showRawMarkdownFile) "Rendered" else "Raw",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                            )
                                        }
                                    }
                                }
                            }

                            if (isLoadingCode) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            } else if (activeFileContent != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(16.dp)
                                ) {
                                    if (isActiveFileMarkdown && !showRawMarkdownFile) {
                                        MarkdownView(
                                            markdown = activeFileContent ?: "",
                                            apiClient = client,
                                            serverBaseUrl = serverAccount.cleanServerUrl,
                                            repoHtmlUrl = repo?.htmlUrl ?: "",
                                            owner = owner,
                                            repoName = repoName,
                                            branch = currentBranch,
                                            directoryPath = currentPath,
                                            fileName = activeFileName ?: "README.md"
                                        )
                                    } else {
                                        Text(
                                            text = activeFileContent ?: "",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
                                ) {
                                    items(fileEntries, key = { it.path }) { entry ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    if (entry.type == "dir") {
                                                        currentPath = entry.path
                                                        loadDirectory(entry.path)
                                                    } else {
                                                        scope.launch {
                                                            isLoadingCode = true
                                                            showRawMarkdownFile = false
                                                            client.getRawFileContent(owner, repoName, entry.path, currentBranch)
                                                                .onSuccess { content ->
                                                                    activeFileContent = content
                                                                    activeFileName = entry.name
                                                                    isLoadingCode = false
                                                                }.onFailure {
                                                                    isLoadingCode = false
                                                                }
                                                        }
                                                    }
                                                }
                                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (entry.type == "dir") Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                                contentDescription = null,
                                                tint = if (entry.type == "dir") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = entry.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (entry.type != "dir" && entry.size > 0) {
                                                Text(
                                                    text = AssetDownloader.formatFileSize(entry.size),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    }

                                    if (isLoadingFolderReadme || folderReadme != null) {
                                        item(key = "folder_readme_${currentPath}_${folderReadme?.fileName ?: "loading"}") {
                                            Card(
                                                shape = RoundedCornerShape(12.dp),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                                border = CardDefaults.outlinedCardBorder(),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                                            ) {
                                                Column(modifier = Modifier.padding(16.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(
                                                            imageVector = Icons.Default.Description,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = folderReadme?.fileName ?: "README.md",
                                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                                        )
                                                    }

                                                    Spacer(modifier = Modifier.height(12.dp))
                                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                    Spacer(modifier = Modifier.height(12.dp))

                                                    val readme = folderReadme
                                                    if (isLoadingFolderReadme && readme == null) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .height(100.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            CircularProgressIndicator()
                                                        }
                                                    } else if (readme != null) {
                                                        MarkdownView(
                                                            markdown = readme.content,
                                                            apiClient = client,
                                                            serverBaseUrl = serverAccount.cleanServerUrl,
                                                            repoHtmlUrl = repo?.htmlUrl ?: "",
                                                            owner = owner,
                                                            repoName = repoName,
                                                            branch = currentBranch,
                                                            directoryPath = currentPath,
                                                            fileName = readme.fileName
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Tab 3: ISSUES
                3 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = issueStateFilter == "open",
                                onClick = { issueStateFilter = "open"; loadIssues() },
                                label = { Text("Open") }
                            )
                            FilterChip(
                                selected = issueStateFilter == "closed",
                                onClick = { issueStateFilter = "closed"; loadIssues() },
                                label = { Text("Closed") }
                            )
                        }

                        if (isLoadingIssues) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else if (issues.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(text = "No $issueStateFilter issues", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(issues, key = { it.id }) { issue ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        border = CardDefaults.outlinedCardBorder()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Default.Adjust,
                                                    contentDescription = null,
                                                    tint = if (issue.state == "open") GitHubDarkGreen else GitHubDarkRed,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "#${issue.number} ${issue.title}",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "Opened by ${issue.user?.login ?: "user"} • ${issue.comments} comments",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Tab 4: PULL REQUESTS
                4 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = pullStateFilter == "open",
                                onClick = { pullStateFilter = "open"; loadPulls() },
                                label = { Text("Open") }
                            )
                            FilterChip(
                                selected = pullStateFilter == "closed",
                                onClick = { pullStateFilter = "closed"; loadPulls() },
                                label = { Text("Closed") }
                            )
                        }

                        if (isLoadingPulls) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else if (pulls.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(text = "No $pullStateFilter pull requests", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(pulls, key = { it.id }) { pr ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        border = CardDefaults.outlinedCardBorder()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.MergeType,
                                                    contentDescription = null,
                                                    tint = if (pr.merged) GitHubDarkPurple else if (pr.state == "open") GitHubDarkGreen else GitHubDarkRed,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "#${pr.number} ${pr.title}",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "${pr.head?.ref} ➔ ${pr.base?.ref} by ${pr.user?.login ?: "user"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
