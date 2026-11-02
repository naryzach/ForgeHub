package com.naryzach.forgehub.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naryzach.forgehub.data.downloader.AssetDownloader
import com.naryzach.forgehub.data.model.Release
import com.naryzach.forgehub.data.model.ReleaseAsset
import com.naryzach.forgehub.ui.theme.GitHubDarkGreen
import com.naryzach.forgehub.ui.theme.GitHubDarkYellow

@Composable
fun ReleaseCard(
    release: Release,
    isLatest: Boolean,
    onDownloadAsset: (ReleaseAsset) -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedBody by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = CardDefaults.outlinedCardBorder()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // Header: Title & Badges
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = release.name?.ifBlank { release.tagName } ?: release.tagName,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Tag chip
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            Text(
                                text = release.tagName,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium
                                ),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        if (isLatest) {
                            BadgeChip(
                                text = "Latest",
                                color = GitHubDarkGreen
                            )
                        } else if (release.prerelease) {
                            BadgeChip(
                                text = "Pre-release",
                                color = GitHubDarkYellow
                            )
                        }
                    }
                }
            }

            // Publish date & author info
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val publishedInfo = release.publishedAt?.take(10) ?: release.createdAt?.take(10) ?: ""
                val authorName = release.author?.login ?: "author"
                Text(
                    text = "Released by $authorName on $publishedInfo",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            // Release Notes / Body
            if (!release.body.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = release.body,
                    style = MaterialTheme.typography.bodySmall.copy(
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = if (expandedBody) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis
                )

                if (release.body.length > 200 || release.body.lines().size > 4) {
                    TextButton(
                        onClick = { expandedBody = !expandedBody },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(
                            text = if (expandedBody) "Show less" else "Read more",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }

            // Assets Section
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Assets (${release.assets.size})",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
            Spacer(modifier = Modifier.height(6.dp))

            if (release.assets.isEmpty()) {
                Text(
                    text = "No binary assets uploaded for this release.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    release.assets.forEach { asset ->
                        AssetItemRow(
                            asset = asset,
                            onDownload = { onDownloadAsset(asset) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AssetItemRow(
    asset: ReleaseAsset,
    onDownload: () -> Unit
) {
    val isApk = asset.name.endsWith(".apk", ignoreCase = true)
    val icon = getAssetIcon(asset.name)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .border(
                1.dp,
                if (isApk) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isApk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = asset.name,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (isApk) FontWeight.Bold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${AssetDownloader.formatFileSize(asset.size)} • ${asset.downloadCount} downloads",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        IconButton(
            onClick = onDownload,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.FileDownload,
                contentDescription = "Download ${asset.name}",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun BadgeChip(
    text: String,
    color: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.15f),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.5f)),
        modifier = Modifier.padding(end = 6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                color = color,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            ),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

private fun getAssetIcon(fileName: String): ImageVector {
    val lower = fileName.lowercase()
    return when {
        lower.endsWith(".apk") || lower.endsWith(".aab") -> Icons.Default.Android
        lower.endsWith(".exe") || lower.endsWith(".msi") -> Icons.Default.DesktopWindows
        lower.endsWith(".dmg") || lower.endsWith(".pkg") -> Icons.Default.LaptopMac
        lower.endsWith(".deb") || lower.endsWith(".rpm") -> Icons.Default.Terminal
        lower.endsWith(".zip") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> Icons.Default.FolderZip
        lower.endsWith(".txt") || lower.endsWith(".sums") || lower.endsWith(".sha256") -> Icons.Default.Description
        else -> Icons.Default.AttachFile
    }
}
