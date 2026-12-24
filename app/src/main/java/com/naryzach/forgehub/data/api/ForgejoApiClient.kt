package com.naryzach.forgehub.data.api

import com.naryzach.forgehub.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resumeWithException

/** What went wrong, in words for the person who uses the app. */
class ForgejoException(message: String, val code: Int = 0, val needsCode: Boolean = false) : IOException(message)

/** One part of a long list, and how long the whole list is if the server tells. */
data class Page<T>(val items: List<T>, val total: Int?)

sealed interface FileContent {
    data class Text(val text: String) : FileContent
    class Picture(val bytes: ByteArray) : FileContent
    data object Binary : FileContent
    data object TooLarge : FileContent
}

class RawHttpResource(val mimeType: String, val encoding: String?, val statusCode: Int, val reasonPhrase: String, val bytes: ByteArray)

/** The address of a server as a person types it, or null if it cannot be one. */
fun parseServerUrl(typed: String): HttpUrl? {
    val text = typed.trim()
    if (text.isEmpty() || text.any(Char::isWhitespace)) return null
    val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
    return url.newBuilder().query(null).fragment(null).username("").password("")
        .encodedPath("/" + url.encodedPath.trim('/')).build()
}

/** Reads from one Forgejo (or Gitea) server. It changes nothing there, except that signing in creates a token. */
class ForgejoApiClient(serverUrl: String, private val token: String) {
    private val server: HttpUrl? = parseServerUrl(serverUrl)
    private val host = server?.host ?: serverUrl

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /** The version of the server, empty if it only tells it to signed-in users. Fails if it is another kind of web page. */
    suspend fun getVersion(): Result<String> = send({ request("version") }) { response ->
        val version = runCatching { json.parseToJsonElement(response.text()).jsonObject["version"] as? JsonPrimitive }.getOrNull()
        version?.contentOrNull ?: throw ForgejoException("There is no Forgejo or Gitea at this address.")
    }.recoverCatching { problem ->
        when ((problem as? ForgejoException)?.code) {
            401, 403 -> ""
            404 -> throw ForgejoException("There is no Forgejo or Gitea at this address.", 404)
            else -> throw problem
        }
    }

    suspend fun createAccessToken(username: String, password: String, code: String, tokenName: String): Result<CreatedTokenResponse> = send({
        val payload = json.encodeToString(CreateTokenRequest(tokenName, SCOPES))
        request("users", username, "tokens").newBuilder()
            .header("Authorization", Credentials.basic(username, password, Charsets.UTF_8))
            .apply {
                if (code.isNotBlank()) {
                    header("X-Forgejo-OTP", code.filterNot(Char::isWhitespace))
                    header("X-Gitea-OTP", code.filterNot(Char::isWhitespace))
                }
            }
            .post(payload.toRequestBody(JSON))
            .build()
    }) { response -> json.decodeFromString<CreatedTokenResponse>(response.text()) }

    suspend fun getCurrentUser(): Result<User> = get("user")

    /** All repositories of the user. The app sorts and filters them itself, so it needs all of them. */
    suspend fun getAllUserRepos(): Result<List<Repository>> = everything(maxPages = 40, id = Repository::id) { page ->
        getPage("user", "repos", page = page, query = mapOf("order_by" to "recentupdate"))
    }

    suspend fun searchRepos(query: String): Result<List<Repository>> = everything(maxPages = 4, id = Repository::id) { page ->
        val filter = mapOf("q" to query.trim(), "sort" to "updated", "order" to "desc")
        send({ request("repos", "search", query = filter + part(page)) }) { response ->
            Page(json.decodeFromString<SearchRepoResponse>(response.text()).data, response.total())
        }
    }

    suspend fun getRepo(owner: String, repo: String): Result<Repository> = get("repos", owner, repo)

    suspend fun getBranches(owner: String, repo: String): Result<List<Branch>> = everything(maxPages = 10, id = Branch::name) { page ->
        getPage("repos", owner, repo, "branches", page = page)
    }

    suspend fun getReleases(owner: String, repo: String, page: Int): Result<Page<Release>> =
        getPage("repos", owner, repo, "releases", page = page)

    suspend fun getIssues(owner: String, repo: String, state: String, page: Int): Result<Page<Issue>> =
        getPage("repos", owner, repo, "issues", page = page, query = mapOf("state" to state, "type" to "issues"))

    suspend fun getPullRequests(owner: String, repo: String, state: String, page: Int): Result<Page<PullRequest>> =
        getPage("repos", owner, repo, "pulls", page = page, query = mapOf("state" to state))

    suspend fun getCommits(owner: String, repo: String, ref: String, page: Int): Result<Page<CommitSummary>> =
        getPage("repos", owner, repo, "commits", page = page, query = mapOf("sha" to ref, "stat" to "false", "verification" to "false", "files" to "false"))

    suspend fun getDirectoryContents(owner: String, repo: String, path: String, ref: String): Result<List<FileEntry>> =
        send({ request("repos", owner, repo, "contents", *segments(path), query = mapOf("ref" to ref)) }) { response ->
            json.decodeFromString<List<FileEntry>?>(response.text()).orEmpty()
        }

    /** Never reads more than what can be shown, however large the file is. */
    suspend fun getFile(owner: String, repo: String, path: String, ref: String): Result<FileContent> {
        val isPicture = path.substringAfterLast('.').lowercase() in PICTURES
        // Large files can be kept elsewhere (Git LFS): "raw" is then only a note, "media" is the file.
        return send({ request("repos", owner, repo, if (isPicture) "media" else "raw", *segments(path), query = mapOf("ref" to ref)) }) { response ->
            val source = response.body!!.source()
            val limit = if (isPicture) MAX_PICTURE else MAX_TEXT
            when {
                source.request(limit + 1) -> FileContent.TooLarge
                isPicture -> FileContent.Picture(source.readByteArray())
                else -> {
                    val bytes = source.readByteArray()
                    if (bytes.take(8000).contains(0.toByte())) FileContent.Binary else FileContent.Text(bytes.decodeToString().removePrefix("\uFEFF"))
                }
            }
        }
    }

    /** Lets the server turn Markdown into HTML, so that it looks as it does in the browser. */
    suspend fun renderMarkup(markdown: String, owner: String, repo: String, ref: String, path: String): Result<String> = send({
        val directory = path.substringBeforeLast('/', "")
        val payload = MarkupRequest(
            text = preprocessMathBlocks(markdown),
            mode = "file",
            context = "/$owner/$repo",
            branchPath = if (directory.isEmpty()) "branch/$ref" else "branch/$ref/$directory",
            filePath = path.substringAfterLast('/')
        )
        request("markup").newBuilder().header("Accept", "text/html, */*")
            .post(json.encodeToString(payload).toRequestBody(JSON)).build()
    }) { response -> response.text().replace(SCRIPT, "") }

    /**
     * A picture of a README. Runs on a thread of the web view.
     *
     * A README names pictures by their address on the web page, which only a signed-in browser may open. The API has the
     * same files and takes the token. Null if the address is not on this server.
     */
    fun fetchPicture(link: String, canonicalRepoUrl: String, ref: String): RawHttpResource? {
        val server = server ?: return null
        val target = onThisServer(link, canonicalRepoUrl).toHttpUrlOrNull()?.takeIf(::isOnThisServer) ?: return null
        val path = target.pathSegments.drop(server.pathSegments.count { it.isNotEmpty() })
        val refParts = ref.split('/').takeIf { path.drop(4).take(it.size) == it } ?: path.drop(4).take(1)
        val file = path.drop(4 + refParts.size)
        if (file.isEmpty() || path[2] !in setOf("media", "raw") || path[3] !in setOf("branch", "tag", "commit")) return fetch(target)
        val query = mapOf("ref" to refParts.joinToString("/"))
        val answers = sequenceOf("media", "raw").mapNotNull { fetch(url(server, "repos", path[0], path[1], it, *file.toTypedArray(), query = query)) }
        return answers.firstOrNull { it.statusCode in 200..299 } ?: RawHttpResource("text/plain", null, 404, "Not Found", ByteArray(0))
    }

    private fun fetch(url: HttpUrl): RawHttpResource? = try {
        http.newCall(Request.Builder().url(url).header("Accept", "*/*").signed().build()).execute().use { response ->
            val type = response.body?.contentType()
            val source = response.body!!.source()
            val isSvg = url.pathSegments.last().endsWith(".svg", ignoreCase = true)
            if (source.request(MAX_PICTURE + 1)) null else RawHttpResource(
                mimeType = if (isSvg) "image/svg+xml" else type?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream",
                encoding = type?.charset()?.name(),
                statusCode = response.code,
                reasonPhrase = response.message.ifBlank { "OK" },
                bytes = source.readByteArray()
            )
        }
    } catch (_: IOException) {
        null
    }

    /** Where the links and pictures of a README in this folder start from. */
    fun baseUrl(owner: String, repo: String, ref: String, folder: String): String {
        val server = server ?: return "https://forgehub.invalid/"
        return server.newBuilder().apply {
            listOf(owner, repo, "media", "branch", *segments(ref), *segments(folder), "").forEach(::addPathSegment)
        }.build().toString()
    }

    fun archiveUrl(owner: String, repo: String, ref: String): String? =
        server?.let { url(it, "repos", owner, repo, "archive", *segments("$ref.zip")).toString() }

    /** The file itself, for a download with the token. */
    fun fileUrl(owner: String, repo: String, path: String, ref: String): String? =
        server?.let { url(it, "repos", owner, repo, "media", *segments(path), query = mapOf("ref" to ref)).toString() }

    /**
     * The same address on the server as the app reaches it. A server writes its own public address into its links, which
     * can be another one than the one the user signed in with, for example over a VPN.
     *
     * @param canonicalRepoUrl the page of the repository as the server writes it, ending in "/owner/repo"
     */
    fun onThisServer(link: String, canonicalRepoUrl: String): String {
        val server = server ?: return link
        val target = link.toHttpUrlOrNull() ?: return link
        val page = canonicalRepoUrl.toHttpUrlOrNull() ?: return link
        if (target.host != page.host || target.port != page.port) return link
        val prefix = page.encodedPath.trimEnd('/').substringBeforeLast('/').substringBeforeLast('/')
        if (!target.encodedPath.startsWith("$prefix/")) return link
        return server.newBuilder().encodedPath(server.encodedPath.trimEnd('/') + target.encodedPath.removePrefix(prefix))
            .encodedQuery(target.encodedQuery).build().toString()
    }

    /** The token may go to an address on the same server, over the same kind of connection, and nowhere else. */
    fun tokenFor(url: String): String? = token.takeIf { it.isNotBlank() && url.toHttpUrlOrNull()?.let(::isOnThisServer) == true }

    private fun isOnThisServer(url: HttpUrl) =
        server != null && url.scheme == server.scheme && url.host == server.host && url.port == server.port

    private fun url(server: HttpUrl, vararg path: String, query: Map<String, String> = emptyMap()): HttpUrl =
        server.newBuilder().addPathSegments("api/v1").apply {
            path.forEach(::addPathSegment)
            query.forEach(::addQueryParameter)
        }.build()

    private fun segments(path: String): Array<String> = path.split('/').filter { it.isNotEmpty() }.toTypedArray()

    private fun request(vararg path: String, query: Map<String, String> = emptyMap()): Request {
        val server = server ?: throw ForgejoException("\"$host\" is not an address of a server.")
        return Request.Builder().url(url(server, *path, query = query)).header("Accept", "application/json").signed().build()
    }

    private fun Request.Builder.signed() = apply { if (token.isNotBlank()) header("Authorization", "token $token") }

    private suspend inline fun <reified T> get(vararg path: String): Result<T> =
        send({ request(*path) }) { response -> json.decodeFromString<T>(response.text()) }

    private suspend inline fun <reified T> getPage(vararg path: String, page: Int, query: Map<String, String> = emptyMap()): Result<Page<T>> =
        send({ request(*path, query = query + part(page)) }) { response ->
            Page(json.decodeFromString<List<T>?>(response.text()).orEmpty(), response.total())
        }

    private fun part(page: Int) = mapOf("page" to "$page", "limit" to "$PAGE_SIZE")

    private fun Response.total() = header("X-Total-Count")?.toIntOrNull()

    /** Asks for one page after the other. A server may send fewer entries per page than asked for. */
    private suspend fun <T> everything(maxPages: Int, id: (T) -> Any, getPage: suspend (Int) -> Result<Page<T>>): Result<List<T>> {
        val found = LinkedHashMap<Any, T>()
        for (page in 1..maxPages) {
            val (items, total) = getPage(page).getOrElse { return Result.failure(it) }
            val before = found.size
            items.forEach { found.putIfAbsent(id(it), it) }
            if (found.size == before || total != null && found.size >= total) break
        }
        return Result.success(found.values.toList())
    }

    private suspend fun <T> send(request: () -> Request, read: (Response) -> T): Result<T> = try {
        Result.success(http.newCall(request()).await { response ->
            if (!response.isSuccessful) throw problem(response)
            read(response)
        })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e as? ForgejoException ?: ForgejoException(inWords(e)))
    }

    private fun problem(response: Response): ForgejoException {
        val body = runCatching { response.peekBody(4000).string() }.getOrDefault("")
        val said = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
            ?.let { (it["message"] as? JsonPrimitive)?.contentOrNull }.orEmpty()
        val isSigningIn = response.request.method == "POST" && response.request.url.pathSegments.last() == "tokens"
        val needsCode = isSigningIn && response.code == 401 &&
            (response.header("X-Forgejo-OTP") ?: response.header("X-Gitea-OTP") != null || "otp" in said.lowercase() || "two-factor" in said.lowercase())
        return ForgejoException(
            when {
                needsCode -> "Enter the current code of your authenticator app."
                isSigningIn && "security key" in said.lowercase() -> "This account uses a security key. Sign in with a token instead."
                isSigningIn && response.code in listOf(401, 403, 404) -> "The user name or the password is wrong. If you sign in through another service or with a passkey, use a token instead."
                response.code == 401 -> "$host does not accept the token anymore. Add the server again to sign in."
                response.code == 403 -> "This token may not read this" + (if (said.isEmpty()) "." else " ($said).")
                response.code == 404 -> "Not found. It was deleted or renamed, or this account may not see it."
                response.code == 429 -> "$host asks to wait a moment before the next try."
                response.code >= 500 -> "$host has a problem of its own (HTTP ${response.code}). Try again later."
                else -> "$host refused this (HTTP ${response.code})" + (if (said.isEmpty()) "." else ": $said")
            },
            response.code, needsCode
        )
    }

    private fun inWords(e: Exception): String = when (e) {
        is UnknownHostException -> "\"$host\" was not found. Check the address and the connection, for example the VPN."
        is SocketTimeoutException -> "$host does not answer.$httpHint"
        is ConnectException -> "$host does not answer on port ${server?.port}."
        is SSLException -> "There is no secure connection to $host.$httpHint"
        is SerializationException, is IllegalArgumentException -> "ForgeHub does not understand the answer of $host."
        else -> "The connection to $host failed.$httpHint"
    }

    /** For somebody who is just typing the address. "https" is what the app assumes. */
    private val httpHint: String get() =
        if (token.isBlank() && server?.isHttps == true) " If this server has no certificate, start its address with http://" else ""

    private fun Response.text() = body?.string().orEmpty()

    companion object {
        const val PAGE_SIZE = 50

        /** The app only reads. */
        val SCOPES = listOf("read:repository", "read:user", "read:issue")
        private const val MAX_TEXT = 1_000_000L
        private const val MAX_PICTURE = 20_000_000L

        /** A proxy such as Cloudflare adds its own script to every page. */
        private val SCRIPT = Regex("<script\\b.*?(</script\\s*>|$)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val PICTURES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
        private val JSON = "application/json".toMediaType()

        /** One for the whole app, so that connections are used again. */
        private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }
}

/** Ends the request as soon as nobody waits for it anymore. */
private suspend fun <T> Call.await(read: (Response) -> T): T = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            waiting.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            waiting.resumeWith(runCatching { response.use(read) })
        }
    })
}
