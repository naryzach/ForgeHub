package com.naryzach.forgehub.ui.screens.repo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.model.Document
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.Load
import com.naryzach.forgehub.ui.components.Busy
import com.naryzach.forgehub.ui.components.ErrorCard
import com.naryzach.forgehub.ui.components.MarkdownView
import com.naryzach.forgehub.ui.components.title
import com.naryzach.forgehub.ui.count

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverviewTab(viewModel: RepoViewModel, repo: Repository, onShowReleases: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        InfoCard {
            if (!repo.description.isNullOrBlank()) {
                Text(text = repo.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                listOfNotNull(
                    if (repo.private) "Private" else "Public",
                    if (repo.fork) "Fork" else null,
                    count(repo.starsCount, "star"),
                    count(repo.forksCount, "fork")
                ).forEach {
                    Text(text = it, style = MaterialTheme.typography.labelMedium, color = quiet, modifier = Modifier.align(Alignment.CenterVertically))
                }
                if (!repo.empty) BranchMenu(viewModel)
            }
        }

        viewModel.releases.items?.firstOrNull { !it.draft && !it.prerelease }?.let { release ->
            Surface(
                onClick = onShowReleases,
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                border = CardDefaults.outlinedCardBorder()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                    Icon(imageVector = Icons.Default.NewReleases, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(text = "Latest: ${release.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (release.assets.isEmpty()) "No files" else count(release.assets.size, "file") + " to download",
                            style = MaterialTheme.typography.labelMedium,
                            color = quiet
                        )
                    }
                    Icon(imageVector = Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        when (val readme = viewModel.readme("")) {
            is Load.Busy -> Busy(Modifier.fillMaxWidth().height(160.dp))
            is Load.Failed -> ErrorCard(readme.message, onRetry = { viewModel.loadFolder("") })
            is Load.Done -> {
                val document = readme.value
                if (document == null || document.text.isBlank()) {
                    Text(
                        text = if (repo.empty) "This repository is still empty." else "This repository has no README.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = quiet,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    DocumentCard(viewModel, repo, document)
                }
            }
        }
    }
}

@Composable
fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = CardDefaults.outlinedCardBorder(),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), content = content)
    }
}

@Composable
fun DocumentCard(viewModel: RepoViewModel, repo: Repository, document: Document, modifier: Modifier = Modifier) {
    InfoCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(imageVector = Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(text = document.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 12.dp))
        DocumentView(viewModel, repo, document)
    }
}

@Composable
fun DocumentView(viewModel: RepoViewModel, repo: Repository, document: Document) = MarkdownView(
    document = document,
    client = viewModel.client,
    repoHtmlUrl = repo.htmlUrl,
    owner = viewModel.owner,
    repoName = viewModel.name,
    branch = viewModel.branch ?: repo.defaultBranch
)
