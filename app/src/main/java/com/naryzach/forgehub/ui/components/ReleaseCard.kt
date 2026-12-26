package com.naryzach.forgehub.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.downloader.AssetDownloader
import com.naryzach.forgehub.data.model.Release
import com.naryzach.forgehub.data.model.ReleaseAsset
import com.naryzach.forgehub.ui.count
import com.naryzach.forgehub.ui.formatDate
import com.naryzach.forgehub.ui.theme.notFinal
import com.naryzach.forgehub.ui.theme.open

private const val SHORT_NOTES = 6

val Release.title: String get() = name?.takeIf { it.isNotBlank() } ?: tagName

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReleaseCard(release: Release, isLatest: Boolean, onDownload: (ReleaseAsset) -> Unit, modifier: Modifier = Modifier) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = CardDefaults.outlinedCardBorder()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = release.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Pill(release.tagName, quiet)
                when {
                    release.draft -> Pill("Draft", MaterialTheme.colorScheme.notFinal)
                    release.prerelease -> Pill("Pre-release", MaterialTheme.colorScheme.notFinal)
                    isLatest -> Pill("Latest", MaterialTheme.colorScheme.open)
                }
            }
            val facts = listOfNotNull(
                release.author?.login?.takeIf { it.isNotBlank() },
                formatDate(release.publishedAt ?: release.createdAt).takeIf { it.isNotEmpty() }
            )
            if (facts.isNotEmpty()) {
                Text(text = facts.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = quiet, modifier = Modifier.padding(top = 8.dp))
            }

            val notes = remember(release.body) { release.body.orEmpty().trim().lines() }
            if (notes.any { it.isNotBlank() }) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 10.dp))
                val isLong = notes.size > SHORT_NOTES + 2
                PlainMarkdown((if (isLong && !isExpanded) notes.take(SHORT_NOTES) else notes).joinToString("\n"))
                if (isLong) {
                    TextButton(onClick = { isExpanded = !isExpanded }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text(if (isExpanded) "Show less" else "Read more")
                    }
                }
            }

            Text(
                text = if (release.assets.isEmpty()) "No files" else count(release.assets.size, "file"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                release.assets.forEach { asset -> AssetRow(asset, onDownload = { onDownload(asset) }) }
            }
        }
    }
}

@Composable
private fun AssetRow(asset: ReleaseAsset, onDownload: () -> Unit) {
    val isApk = asset.name.endsWith(".apk", ignoreCase = true)
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, if (isApk) primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Download", onClick = onDownload)
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = assetIcon(asset.name),
                contentDescription = null,
                tint = if (isApk) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    text = asset.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isApk) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${AssetDownloader.formatFileSize(asset.size)} • ${count(asset.downloadCount.toInt(), "download")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(imageVector = Icons.Outlined.FileDownload, contentDescription = null, tint = primary, modifier = Modifier.size(20.dp))
        }
    }
}

private fun assetIcon(fileName: String): ImageVector = when (fileName.lowercase().substringAfterLast('.')) {
    "apk", "aab" -> Icons.Default.Android
    "exe", "msi" -> Icons.Default.DesktopWindows
    "dmg", "pkg" -> Icons.Default.LaptopMac
    "deb", "rpm" -> Icons.Default.Terminal
    "zip", "gz", "tgz", "xz", "7z" -> Icons.Default.FolderZip
    "txt", "sums", "sha256", "md" -> Icons.Default.Description
    else -> Icons.Default.AttachFile
}
