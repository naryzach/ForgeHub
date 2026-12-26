package com.naryzach.forgehub.ui.screens.repo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.naryzach.forgehub.data.api.FileContent
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.model.CommitSummary
import com.naryzach.forgehub.data.model.Document
import com.naryzach.forgehub.data.model.FileEntry
import com.naryzach.forgehub.data.model.Issue
import com.naryzach.forgehub.data.model.PullRequest
import com.naryzach.forgehub.data.model.Release
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.Load
import com.naryzach.forgehub.ui.PagedList
import com.naryzach.forgehub.ui.toLoad
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/** A file the user opened. A Markdown file also comes as a document. */
class OpenFile(val content: FileContent, val document: Document?)

private val MARKDOWN = setOf("md", "markdown", "mkd")
private val READMES = listOf("readme.md", "readme.markdown", "readme.mkd", "readme.txt", "readme")

/** One repository. Everything read stays here, so going back to a tab or a folder shows it at once. */
class RepoViewModel(val client: ForgejoApiClient, val owner: String, val name: String) : ViewModel() {
    var repo by mutableStateOf<Load<Repository>>(Load.Busy)
        private set

    /** The branch shown, null until the server said which one is the default. */
    var branch by mutableStateOf<String?>(null)
        private set
    var branches by mutableStateOf<List<String>>(emptyList())
        private set

    /** Folders and README files by path. The root is "". */
    private val folders = mutableStateMapOf<String, Load<List<FileEntry>>>()
    private val readmes = mutableStateMapOf<String, Load<Document?>>()
    var path by mutableStateOf("")
        private set
    var fileEntry by mutableStateOf<FileEntry?>(null)
        private set
    var file by mutableStateOf<Load<OpenFile>>(Load.Busy)
        private set
    private var fileJob: Job? = null

    /** Everything that belongs to the shown branch ends when the user takes another one. */
    private val branchScope: CoroutineScope = viewModelScope + SupervisorJob(viewModelScope.coroutineContext.job)

    var issueState by mutableStateOf("open")
        private set
    var pullState by mutableStateOf("open")
        private set
    val releases = PagedList(viewModelScope, Release::id) { client.getReleases(owner, name, it) }
    val issues = PagedList(viewModelScope, Issue::id) { client.getIssues(owner, name, issueState, it) }
    val pulls = PagedList(viewModelScope, PullRequest::id) { client.getPullRequests(owner, name, pullState, it) }
    val commits = PagedList(viewModelScope, CommitSummary::sha) { client.getCommits(owner, name, branch.orEmpty(), it) }

    val repository: Repository? get() = (repo as? Load.Done)?.value

    init {
        refresh()
    }

    /** Reads the repository, and anew what was already open. */
    fun refresh() {
        viewModelScope.launch {
            val answer = client.getRepo(owner, name)
            // What is already shown is better than an error in its place.
            if (repo !is Load.Done || answer.isSuccess) repo = answer.toLoad()
            val found = answer.getOrNull() ?: return@launch
            showBranch(branch ?: found.defaultBranch)
            if (found.empty) return@launch
            client.getBranches(owner, name).onSuccess { all -> branches = all.map { it.name } }
        }
        listOf(releases, issues, pulls).filter { it.items != null || it.error != null }.forEach { it.refresh() }
        releases.loadOnce()
    }

    fun showBranch(newBranch: String) {
        branchScope.coroutineContext.cancelChildren()
        val isOther = newBranch != branch
        branch = newBranch
        folders.clear()
        readmes.clear()
        val showsCommits = commits.items != null || commits.isLoading || commits.error != null
        commits.clear()
        if (showsCommits) commits.loadOnce()
        if (isOther) {
            path = ""
            fileEntry = null
        }
        loadFolder("")
        if (path.isNotEmpty()) loadFolder(path)
        fileEntry?.let(::open)
    }

    fun folder(path: String): Load<List<FileEntry>> = folders[path] ?: Load.Busy

    fun readme(path: String): Load<Document?> = readmes[path] ?: when (val folder = folder(path)) {
        is Load.Failed -> folder
        else -> Load.Busy
    }

    fun loadFolder(path: String) {
        val branch = branch ?: return
        if (folders[path] is Load.Busy) return
        folders[path] = Load.Busy
        readmes.remove(path)
        branchScope.launch {
            val isEmpty = path.isEmpty() && repository?.empty == true
            val entries = if (isEmpty) Result.success(emptyList()) else client.getDirectoryContents(owner, name, path, branch)
            folders[path] = entries.map { all -> all.sortedWith(compareBy({ it.type != "dir" }, { it.name.lowercase() })) }.toLoad()
            entries.onSuccess { all ->
                val readme = READMES.firstNotNullOfOrNull { name -> all.firstOrNull { it.type == "file" && it.name.equals(name, ignoreCase = true) } }
                readmes[path] = if (readme == null) Load.Done(null) else read(readme, branch).map { it.document }.toLoad()
            }
        }
    }

    fun open(entry: FileEntry) {
        if (entry.type == "dir") {
            path = entry.path
            if (folders[path] !is Load.Done) loadFolder(path)
            return
        }
        val branch = branch ?: return
        fileEntry = entry
        file = Load.Busy
        fileJob?.cancel()
        fileJob = branchScope.launch { file = read(entry, branch).toLoad() }
    }

    /** Leaves a file or a folder. False if there is nothing to leave. */
    fun up(): Boolean {
        when {
            fileEntry != null -> {
                fileJob?.cancel()
                fileEntry = null
            }
            path.isNotEmpty() -> {
                path = path.substringBeforeLast('/', "")
                if (folders[path] !is Load.Done) loadFolder(path)
            }
            else -> return false
        }
        return true
    }

    private suspend fun read(entry: FileEntry, branch: String): Result<OpenFile> {
        val content = client.getFile(owner, name, entry.path, branch).getOrElse { return Result.failure(it) }
        if (content !is FileContent.Text) return Result.success(OpenFile(content, null))
        val isReadme = entry.name.lowercase() in READMES
        val isMarkdown = entry.name.substringAfterLast('.', "").lowercase() in MARKDOWN
        // Without an answer the app shows the text with its own simple formatting.
        val html = if (isMarkdown) client.renderMarkup(content.text, owner, name, branch, entry.path).getOrNull() else null
        return Result.success(OpenFile(content, if (isMarkdown || isReadme) Document(entry.name, entry.path, content.text, html) else null))
    }

    fun showIssues(state: String) {
        if (state == issueState) return
        issueState = state
        issues.clear()
        issues.loadOnce()
    }

    fun showPulls(state: String) {
        if (state == pullState) return
        pullState = state
        pulls.clear()
        pulls.loadOnce()
    }

    /** The page of something on the server, at the address the user signed in with. */
    fun webUrl(link: String): String = client.onThisServer(link, repository?.htmlUrl.orEmpty())
}
