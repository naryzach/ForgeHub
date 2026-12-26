package com.naryzach.forgehub.ui.screens.home

import android.os.SystemClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.api.ForgejoException
import com.naryzach.forgehub.data.model.RepoSort
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.epochSeconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class RepoFilter(val label: String, val accepts: (Repository) -> Boolean) {
    ALL("All", { true }),
    SOURCES("Sources", { !it.fork }),
    FORKS("Forks", { it.fork })
}

class HomeViewModel(private val client: ForgejoApiClient) : ViewModel() {
    private var mine by mutableStateOf<List<Repository>?>(null)
    private var found by mutableStateOf<List<Repository>?>(null)
    private var job: Job? = null
    private var loadedAt = 0L

    var query by mutableStateOf("")
        private set
    var filter by mutableStateOf(RepoFilter.ALL)
    var sort by mutableStateOf(RepoSort.RECENTLY_UPDATED)
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The token was deleted on the server, so trying again does not help. */
    var needsSignIn by mutableStateOf(false)
        private set

    /** Null as long as there is no answer: the user's own repositories, or everything on the server that fits the search. */
    val repos: List<Repository>? get() = if (query.isBlank()) mine else found

    val shown: List<Repository> by derivedStateOf { repos.orEmpty().filter(filter.accepts).sortedWith(sort.order()) }

    init {
        refresh()
    }

    fun search(text: String) {
        val isSame = text.trim() == query.trim()
        query = text
        if (isSame) return
        found = null
        if (text.isBlank() && mine != null) {
            job?.cancel()
            isLoading = false
            error = null
        } else {
            load(wait = 400)
        }
    }

    fun refresh() = load(wait = 0)

    /** The list stays while the user looks at a repository. After a while it is worth asking again. */
    fun refreshIfOld() {
        if (loadedAt != 0L && !isLoading && SystemClock.elapsedRealtime() - loadedAt > 5 * 60_000) refresh()
    }

    private fun load(wait: Long) {
        job?.cancel()
        isLoading = true
        error = null
        val query = query
        job = viewModelScope.launch {
            // Not one request for every letter.
            delay(wait)
            val result = if (query.isBlank()) client.getAllUserRepos() else client.searchRepos(query)
            result.onSuccess {
                if (query.isBlank()) mine = it else found = it
                loadedAt = SystemClock.elapsedRealtime()
            }.onFailure {
                error = it.message
                needsSignIn = (it as? ForgejoException)?.code == 401
            }
            isLoading = false
        }
    }
}

fun RepoSort.order(): Comparator<Repository> {
    val byName = compareBy<Repository> { it.name.lowercase() }
    return when (this) {
        RepoSort.RECENTLY_UPDATED -> compareByDescending<Repository> { maxOf(epochSeconds(it.updatedAt), epochSeconds(it.createdAt)) }.then(byName)
        RepoSort.NAME_ASC -> byName
        RepoSort.NAME_DESC -> byName.reversed()
        RepoSort.NEWEST -> compareByDescending<Repository> { epochSeconds(it.createdAt) }.then(byName)
        RepoSort.OLDEST -> compareBy<Repository> { epochSeconds(it.createdAt).takeIf { time -> time > 0 } ?: Long.MAX_VALUE }.then(byName)
        RepoSort.MOST_STARS -> compareByDescending<Repository> { it.starsCount }.then(byName)
        RepoSort.MOST_RELEASES -> compareByDescending<Repository> { it.releaseCount }.then(byName)
    }
}
