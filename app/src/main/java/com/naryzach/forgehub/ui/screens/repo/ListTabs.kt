package com.naryzach.forgehub.ui.screens.repo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.model.Label
import com.naryzach.forgehub.data.model.PullRequest
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.components.Message
import com.naryzach.forgehub.ui.components.ReleaseCard
import com.naryzach.forgehub.ui.count
import com.naryzach.forgehub.ui.formatDate
import com.naryzach.forgehub.ui.theme.closed
import com.naryzach.forgehub.ui.theme.merged
import com.naryzach.forgehub.ui.theme.open

@Composable
fun ReleasesTab(viewModel: RepoViewModel, repo: Repository) {
    if (!repo.hasReleases) return Message("Releases are turned off in this repository.")
    val context = LocalContext.current
    val latest = viewModel.releases.items?.firstOrNull { !it.draft && !it.prerelease }?.id
    PagedColumn(viewModel.releases, key = { it.id }, nothing = "There are no releases yet.", spacing = 14) { release ->
        ReleaseCard(release, isLatest = release.id == latest, onDownload = { download(context, viewModel, it.browserDownloadUrl, it.name) })
    }
}

@Composable
fun IssuesTab(viewModel: RepoViewModel, repo: Repository) {
    if (!repo.hasIssues) return Message("Issues are turned off in this repository.")
    val uriHandler = LocalUriHandler.current
    StateChips(viewModel.issueState, viewModel::showIssues)
    PagedColumn(viewModel.issues, key = { it.id }, nothing = "No ${viewModel.issueState} issues", spacing = 8) { issue ->
        val isOpen = issue.state == "open"
        ItemCard(
            icon = Icons.Default.Adjust,
            state = if (isOpen) "Open" else "Closed",
            color = if (isOpen) MaterialTheme.colorScheme.open else MaterialTheme.colorScheme.merged,
            title = "#${issue.number} ${issue.title}",
            facts = listOf(issue.user?.login.orEmpty(), formatDate(issue.createdAt), if (issue.comments > 0) count(issue.comments, "comment") else ""),
            labels = issue.labels,
            onClick = { uriHandler.openUri(viewModel.webUrl(issue.htmlUrl)) }
        )
    }
}

private val PullRequest.isMerged: Boolean get() = merged || mergedAt != null

@Composable
fun PullsTab(viewModel: RepoViewModel, repo: Repository) {
    if (!repo.hasPullRequests) return Message("Pull requests are turned off in this repository.")
    val uriHandler = LocalUriHandler.current
    StateChips(viewModel.pullState, viewModel::showPulls)
    PagedColumn(viewModel.pulls, key = { it.id }, nothing = "No ${viewModel.pullState} pull requests", spacing = 8) { pull ->
        ItemCard(
            icon = Icons.AutoMirrored.Filled.MergeType,
            state = if (pull.isMerged) "Merged" else if (pull.state == "open") "Open" else "Closed",
            color = with(MaterialTheme.colorScheme) { if (pull.isMerged) merged else if (pull.state == "open") open else closed },
            title = "#${pull.number} ${pull.title}",
            facts = listOf(pull.user?.login.orEmpty(), formatDate(pull.createdAt), "${pull.head?.ref.orEmpty()} → ${pull.base?.ref.orEmpty()}"),
            labels = pull.labels,
            onClick = { uriHandler.openUri(viewModel.webUrl(pull.htmlUrl)) }
        )
    }
}

/** Something that has its own page on the server. */
@Composable
fun LinkCard(onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.clickable(onClickLabel = "Open in the browser", onClick = onClick).padding(12.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemCard(icon: ImageVector, state: String, color: Color, title: String, facts: List<String>, labels: List<Label>, onClick: () -> Unit) {
    LinkCard(onClick) {
        Row {
            Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.padding(top = 2.dp).size(16.dp))
            Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            Text(text = state, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
            facts.filter { it.isNotBlank() }.forEach {
                Text(text = it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (labels.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                labels.forEach { LabelPill(it) }
            }
        }
    }
}

/** The color comes as a dot, because on a text many of the colors could not be read. */
@Composable
private fun LabelPill(label: Label) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
            Surface(shape = CircleShape, color = labelColor(label.color), modifier = Modifier.size(8.dp)) {}
            Text(
                text = label.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

internal fun labelColor(hex: String): Color {
    val rgb = hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16) ?: 0x888888
    return Color(0xFF000000 or rgb)
}
