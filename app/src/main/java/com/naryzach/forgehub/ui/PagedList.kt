package com.naryzach.forgehub.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.naryzach.forgehub.data.api.Page
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What a part of a screen has to show: nothing yet, a problem or the thing itself. */
sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Failed(val message: String) : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
}

fun <T> Result<T>.toLoad(): Load<T> = fold({ Load.Done(it) }, { Load.Failed(it.message ?: "Something went wrong.") })

/** A long list that is read from the server in parts, the next one when the user gets to the end. */
class PagedList<T>(private val scope: CoroutineScope, private val id: (T) -> Any, private val load: suspend (page: Int) -> Result<Page<T>>) {
    /** Null as long as nothing was read. */
    var items by mutableStateOf<List<T>?>(null)
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hasMore by mutableStateOf(false)
        private set
    private var pages = 0
    private var job: Job? = null

    fun loadOnce() {
        if (items == null && !isLoading) read(1)
    }

    fun loadMore() {
        if (hasMore && !isLoading) read(pages + 1)
    }

    /** Reads the list anew. What is shown stays until the answer is there. */
    fun refresh() = read(1)

    /** For another question, such as "closed" instead of "open": the old answer must not be shown for it. */
    fun clear() {
        job?.cancel()
        items = null
        total = null
        error = null
        hasMore = false
        isLoading = false
        pages = 0
    }

    private fun read(page: Int) {
        job?.cancel()
        isLoading = true
        error = null
        job = scope.launch {
            load(page).onSuccess { answer ->
                val before = if (page == 1) emptyList() else items.orEmpty()
                val all = (before + answer.items).distinctBy(id)
                items = all
                total = answer.total
                pages = page
                hasMore = all.size > before.size && (answer.total?.let { all.size < it } ?: true)
            }.onFailure { error = it.message }
            isLoading = false
        }
    }
}
