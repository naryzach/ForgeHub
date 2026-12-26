package com.naryzach.forgehub.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ForkRight
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.count
import com.naryzach.forgehub.ui.formatDate

/** @param isForeign the repository belongs to somebody else, so the owner is worth telling */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepoCard(repo: Repository, isForeign: Boolean, onClick: () -> Unit, onReleasesClick: () -> Unit, modifier: Modifier = Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.clickable(onClick = onClick).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (repo.fork) Icons.Outlined.ForkRight else Icons.Default.Book,
                    contentDescription = if (repo.fork) "Fork" else null,
                    tint = quiet,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (isForeign) "${repo.owner?.login}/${repo.name}" else repo.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Pill(if (repo.private) "Private" else "Public", quiet)
            }

            if (!repo.description.isNullOrBlank()) {
                Text(
                    text = repo.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = quiet,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                if (repo.releaseCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClickLabel = "Show the releases", onClick = onReleasesClick)
                            .heightIn(min = 40.dp)
                            .padding(end = 4.dp)
                    ) {
                        Icon(imageVector = Icons.Outlined.LocalOffer, contentDescription = null, tint = primary, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = count(repo.releaseCount, "release"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = primary
                        )
                    }
                }
                if (repo.starsCount > 0) Number(Icons.Default.Star, repo.starsCount, "Stars", Modifier.align(Alignment.CenterVertically))
                if (repo.forksCount > 0) Number(Icons.Outlined.ForkRight, repo.forksCount, "Forks", Modifier.align(Alignment.CenterVertically))
                val date = formatDate(repo.updatedAt)
                if (date.isNotEmpty()) {
                    Text(
                        text = "Updated $date",
                        style = MaterialTheme.typography.labelMedium,
                        color = quiet,
                        modifier = Modifier.align(Alignment.CenterVertically).padding(vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun Number(icon: ImageVector, n: Int, meaning: String, modifier: Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(imageVector = icon, contentDescription = meaning, tint = quiet, modifier = Modifier.size(14.dp))
        Spacer(modifier = Modifier.width(3.dp))
        Text(text = "$n", style = MaterialTheme.typography.labelMedium, color = quiet)
    }
}
