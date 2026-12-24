package com.naryzach.forgehub.ui.screens.repo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naryzach.forgehub.data.api.FileContent
import com.naryzach.forgehub.data.downloader.AssetDownloader
import com.naryzach.forgehub.data.model.CommitSummary
import com.naryzach.forgehub.data.model.FileEntry
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.Load
import com.naryzach.forgehub.ui.components.Busy
import com.naryzach.forgehub.ui.components.Message
import com.naryzach.forgehub.ui.formatDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Compose lays out a text as a whole. In parts of this length even a file of one endless line stays quick. */
private const val LONGEST_LINE = 1000

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodeTab(viewModel: RepoViewModel, repo: Repository) {
    if (repo.empty) {
        Message("This repository is still empty.")
        return
    }
    var showCommits by rememberSaveable { mutableStateOf(false) }
    FlowRow(modifier = Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !showCommits, onClick = { showCommits = false }, label = { Text("Files") })
        FilterChip(selected = showCommits, onClick = { showCommits = true }, label = { Text("Commits") })
        BranchMenu(viewModel)
    }
    if (showCommits) {
        PagedColumn(viewModel.commits, key = { it.sha }, nothing = "No commits", spacing = 8) { CommitCard(it, viewModel) }
    } else {
        Files(viewModel, repo)
    }
}

@Composable
private fun Files(viewModel: RepoViewModel, repo: Repository) {
    val folders = rememberSaveableStateHolder()
    val entry = viewModel.fileEntry
    val file = (viewModel.file as? Load.Done)?.value
    var showSource by rememberSaveable(entry?.path) { mutableStateOf(false) }

    if (entry != null || viewModel.path.isNotEmpty()) {
        val context = LocalContext.current
        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 4.dp)) {
                IconButton(onClick = { viewModel.up() }) {
                    Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (entry != null) "Close the file" else "To the folder above")
                }
                Text(
                    // The end of a path tells the most.
                    text = (entry?.path ?: viewModel.path).let { if (it.length > 80) "…" + it.takeLast(80) else it },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (entry != null && file?.document != null) {
                    TextButton(onClick = { showSource = !showSource }) { Text(if (showSource) "Page" else "Source") }
                }
                if (entry != null) {
                    IconButton(onClick = {
                        viewModel.client.fileUrl(viewModel.owner, viewModel.name, entry.path, viewModel.branch.orEmpty())
                            ?.let { download(context, viewModel, it, entry.name) }
                    }) { Icon(imageVector = Icons.Default.Download, contentDescription = "Download ${entry.name}") }
                }
            }
        }
    }

    if (entry == null) {
        // Every folder is still where it was when the user comes back to it.
        folders.SaveableStateProvider("${viewModel.branch}:${viewModel.path}") { Folder(viewModel, repo) }
        return
    }
    when (val answer = viewModel.file) {
        is Load.Busy -> Busy()
        is Load.Failed -> Message(answer.message, onRetry = { viewModel.open(entry) })
        is Load.Done -> {
            val document = answer.value.document
            when (val content = answer.value.content) {
                is FileContent.TooLarge -> Message("This file is too large to show here. You can download it.")
                is FileContent.Binary -> Message("This is not a text. You can download the file.")
                is FileContent.Picture -> Picture(content.bytes, entry.name)
                is FileContent.Text ->
                    if (document == null || showSource) {
                        Source(content.text)
                    } else {
                        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { DocumentView(viewModel, repo, document) }
                    }
            }
        }
    }
}

@Composable
private fun Folder(viewModel: RepoViewModel, repo: Repository) {
    val path = viewModel.path
    when (val folder = viewModel.folder(path)) {
        is Load.Busy -> Busy()
        is Load.Failed -> Message(folder.message, onRetry = { viewModel.loadFolder(path) })
        is Load.Done -> LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(folder.value, key = { it.path }) { entry ->
                FileRow(entry, onClick = { viewModel.open(entry) })
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            val readme = (viewModel.readme(path) as? Load.Done)?.value
            if (readme != null) {
                item(key = "/README") { DocumentCard(viewModel, repo, readme, Modifier.padding(16.dp)) }
            }
        }
    }
}

@Composable
private fun FileRow(entry: FileEntry, onClick: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val isFolder = entry.type == "dir"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // A submodule is another repository. There is nothing of it here to open.
        modifier = Modifier.fillMaxWidth().clickable(enabled = entry.type != "submodule", onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Icon(
            imageVector = when (entry.type) {
                "dir" -> Icons.Default.Folder
                "file" -> Icons.AutoMirrored.Filled.InsertDriveFile
                else -> Icons.Default.Link
            },
            contentDescription = if (isFolder) "Folder" else null,
            tint = if (isFolder) MaterialTheme.colorScheme.primary else quiet,
            modifier = Modifier.size(20.dp)
        )
        Text(text = entry.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        val note = when (entry.type) {
            "file" -> AssetDownloader.formatFileSize(entry.size)
            "symlink" -> "Link" + entry.target?.let { " to $it" }.orEmpty()
            "submodule" -> "Submodule"
            else -> ""
        }
        if (note.isNotEmpty()) Text(text = note, style = MaterialTheme.typography.labelMedium, color = quiet, modifier = Modifier.widthIn(max = 140.dp))
    }
}

@Composable
private fun Source(text: String) {
    val lines = remember(text) {
        text.removeSuffix("\n").lines().flatMapIndexed { index, line ->
            line.trimEnd('\r').chunked(LONGEST_LINE).ifEmpty { listOf("") }.mapIndexed { part, piece -> (if (part == 0) "${index + 1}" else "") to piece }
        }
    }
    val numberWidth = (lines.last().first.length.coerceAtLeast(2) * 8 + 8).dp
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 24.dp)) {
        itemsIndexed(lines) { _, (number, line) ->
            Row {
                Text(
                    text = number,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.End,
                    softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(min = numberWidth)
                )
                Text(text = line, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun Picture(bytes: ByteArray, name: String) {
    val picture by produceState<Load<Bitmap>>(Load.Busy, bytes) {
        val bitmap = withContext(Dispatchers.Default) { decode(bytes) }
        value = if (bitmap == null) Load.Failed("This picture cannot be shown. You can download the file.") else Load.Done(bitmap)
    }
    when (val answer = picture) {
        is Load.Busy -> Busy()
        is Load.Failed -> Message(answer.message)
        is Load.Done -> Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(bitmap = answer.value.asImageBitmap(), contentDescription = name)
        }
    }
}

/** At most about 2000 pixels wide and high. A photo in full size would take a hundred megabytes. */
private fun decode(bytes: ByteArray): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inSampleSize = generateSequence(1) { it * 2 }.first { maxOf(options.outWidth, options.outHeight) / it <= 2048 }
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

@Composable
private fun CommitCard(commit: CommitSummary, viewModel: RepoViewModel) {
    val uriHandler = LocalUriHandler.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    LinkCard(onClick = { commit.htmlUrl?.let { uriHandler.openUri(viewModel.webUrl(it)) } }) {
        Text(
            text = commit.commit?.message.orEmpty().lines().first().ifBlank { "No message" },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        val facts = listOfNotNull(commit.sha.take(7), commit.commit?.author?.name, formatDate(commit.commit?.author?.date)).filter { it.isNotBlank() }
        Text(text = facts.joinToString(" • "), style = MaterialTheme.typography.labelMedium, color = quiet, modifier = Modifier.padding(top = 4.dp))
    }
}
