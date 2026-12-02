package com.naryzach.forgehub.data.api

import com.naryzach.forgehub.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ForgejoApiClient(
    private val baseUrl: String,
    private val token: String
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val requestBuilder = original.newBuilder()
            if (original.header("Accept") == null) {
                requestBuilder.header("Accept", "application/json")
            }
            if (token.isNotBlank()) {
                requestBuilder.header("Authorization", "token $token")
            }
            chain.proceed(requestBuilder.build())
        }
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private val cleanBaseUrl = baseUrl.trim().trimEnd('/')
    private val apiRoot = "$cleanBaseUrl/api/v1"

    suspend fun checkServerHealth(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url("$apiRoot/version").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Result.failure(IOException("Server error ${response.code}: ${response.message}"))
                } else {
                    Result.success(response.body?.string() ?: "")
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createAccessToken(
        username: String,
        password: String,
        otp: String? = null,
        tokenName: String = "ForgeHub Android (${System.currentTimeMillis() % 10000})",
        scopes: List<String> = listOf("read:repository", "read:user", "read:issue")
    ): Result<CreatedTokenResponse> = withContext(Dispatchers.IO) {
        try {
            val credentials = Credentials.basic(username, password)
            val payload = json.encodeToString(
                CreateTokenRequest.serializer(),
                CreateTokenRequest(name = tokenName, scopes = scopes)
            )
            val requestBuilder = Request.Builder()
                .url("$apiRoot/users/$username/tokens")
                .header("Authorization", credentials)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json".toMediaType()))

            if (!otp.isNullOrBlank()) {
                requestBuilder.header("X-FORGEJO-OTP", otp.trim())
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val body = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    val cleanError = when {
                        body.contains("user's password is invalid") -> 
                            "Invalid password or username. Please check your credentials."
                        body.contains("X-FORGEJO-OTP") || body.contains("two-factor") || body.contains("2fa") -> 
                            "Two-factor authentication code required. Please enter your 2FA / TOTP code."
                        body.contains("token already exists") -> 
                            "Token already exists on server. Retrying with a new name..."
                        response.code == 401 -> 
                            "Sign-in rejected by server (401). If your instance uses Passkey, WebAuthn, or SSO, please use the 'Manual Token' tab."
                        response.code == 403 ->
                            "Access denied (403). The server rejected the token creation request."
                        else -> "Sign-in error (${response.code})"
                    }
                    Result.failure(IOException(cleanError))
                } else {
                    Result.success(json.decodeFromString<CreatedTokenResponse>(body))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getCurrentUser(): Result<User> = withContext(Dispatchers.IO) {
        get("$apiRoot/user")
    }

    suspend fun getUserRepos(page: Int = 1, limit: Int = 50): Result<List<Repository>> = withContext(Dispatchers.IO) {
        get("$apiRoot/user/repos?page=$page&limit=$limit&order_by=recentupdate")
    }

    suspend fun getAllUserRepos(pageSize: Int = 50, maxPages: Int = 20): Result<List<Repository>> = withContext(Dispatchers.IO) {
        try {
            val collected = LinkedHashMap<Long, Repository>()
            var page = 1
            var effectivePageSize = pageSize

            while (page <= maxPages) {
                val url = "$apiRoot/user/repos?page=$page&limit=$pageSize&order_by=recentupdate"
                val request = Request.Builder().url(url).build()
                val (totalCount, batch) = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(IOException("Server error ${response.code}: ${response.message}"))
                    }
                    val total = response.header("X-Total-Count")?.toIntOrNull()
                    val body = response.body?.string() ?: "[]"
                    total to json.decodeFromString<List<Repository>>(body)
                }

                if (batch.isEmpty()) break

                if (page == 1 && batch.size < pageSize) {
                    effectivePageSize = batch.size
                }

                val beforeSize = collected.size
                for (repo in batch) {
                    collected[repo.id] = repo
                }

                if (collected.size == beforeSize) {
                    break
                }
                if (totalCount != null && collected.size >= totalCount) {
                    break
                }
                if (totalCount == null && batch.size < effectivePageSize) {
                    break
                }
                page++
            }

            Result.success(collected.values.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun searchRepos(query: String): Result<List<Repository>> = withContext(Dispatchers.IO) {
        if (query.isBlank()) {
            return@withContext getAllUserRepos()
        }

        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$apiRoot/repos/search?q=$encoded&limit=50&sort=updated&order=desc"

        try {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IOException("Server error ${response.code}: ${response.message}"))
                }
                val body = response.body?.string() ?: "{}"
                val searchResult = json.decodeFromString<SearchRepoResponse>(body)
                Result.success(searchResult.data)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getRepo(owner: String, repo: String): Result<Repository> = withContext(Dispatchers.IO) {
        get("$apiRoot/repos/$owner/$repo")
    }

    suspend fun getReleases(owner: String, repo: String): Result<List<Release>> = withContext(Dispatchers.IO) {
        get("$apiRoot/repos/$owner/$repo/releases")
    }

    suspend fun getIssues(owner: String, repo: String, state: String = "open"): Result<List<Issue>> = withContext(Dispatchers.IO) {
        get("$apiRoot/repos/$owner/$repo/issues?state=$state&type=issues")
    }

    suspend fun getPullRequests(owner: String, repo: String, state: String = "open"): Result<List<PullRequest>> = withContext(Dispatchers.IO) {
        get("$apiRoot/repos/$owner/$repo/pulls?state=$state")
    }

    suspend fun getBranches(owner: String, repo: String): Result<List<Branch>> = withContext(Dispatchers.IO) {
        get("$apiRoot/repos/$owner/$repo/branches")
    }

    suspend fun getTags(owner: String, repo: String): Result<List<Tag>> = withContext(Dispatchers.IO) {
        get("$apiRoot/repos/$owner/$repo/tags")
    }

    suspend fun getReadme(owner: String, repo: String, ref: String = "main"): Result<String> = withContext(Dispatchers.IO) {
        getReadmeInDirectory(owner, repo, "", ref).map { it.content }
    }

    suspend fun getReadmeInDirectory(
        owner: String,
        repo: String,
        directoryPath: String = "",
        ref: String = "main",
        entries: List<FileEntry>? = null
    ): Result<ReadmeResult> = withContext(Dispatchers.IO) {
        val cleanDir = directoryPath.trim('/')
        if (entries != null) {
            val priorityNames = listOf("readme.md", "readme.markdown", "readme.mkd", "readme.txt", "readme")
            val matched = priorityNames.firstNotNullOfOrNull { target ->
                entries.firstOrNull { it.type == "file" && it.name.equals(target, ignoreCase = true) }
            } ?: return@withContext Result.failure(IOException("No README in directory"))

            return@withContext getRawFileContent(owner, repo, matched.path, ref).map { content ->
                ReadmeResult(fileName = matched.name, path = matched.path, content = content)
            }
        }

        val candidates = listOf("README.md", "readme.md", "Readme.md", "README.markdown", "README")
        var firstError: Result<String>? = null
        for (name in candidates) {
            val fullPath = if (cleanDir.isEmpty()) name else "$cleanDir/$name"
            val res = getRawFileContent(owner, repo, fullPath, ref)
            if (res.isSuccess && res.getOrNull()?.isNotBlank() == true) {
                return@withContext Result.success(
                    ReadmeResult(fileName = name, path = fullPath, content = res.getOrNull() ?: "")
                )
            }
            if (firstError == null) firstError = res
        }

        Result.failure(firstError?.exceptionOrNull() ?: IOException("No README found"))
    }

    suspend fun renderMarkup(
        markdown: String,
        owner: String,
        repo: String,
        ref: String = "main",
        directoryPath: String = "",
        fileName: String = "README.md"
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanDir = directoryPath.trim('/')
            val branchPath = if (cleanDir.isEmpty()) "branch/$ref" else "branch/$ref/$cleanDir"
            val preprocessed = preprocessMathBlocks(markdown)
            val payload = json.encodeToString(
                MarkupRequest.serializer(),
                MarkupRequest(
                    text = preprocessed,
                    mode = "file",
                    context = "/$owner/$repo",
                    branchPath = branchPath,
                    filePath = fileName,
                    wiki = false
                )
            )
            val request = Request.Builder()
                .url("$apiRoot/markup")
                .header("Accept", "text/html, */*")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Result.failure(IOException("Server error ${response.code}: ${response.message}"))
                } else {
                    val rawHtml = response.body?.string() ?: ""
                    // Strip any injected <script> tags (e.g. Cloudflare analytics beacon)
                    val cleanHtml = SCRIPT_TAG_REGEX.replace(rawHtml, "")
                    Result.success(cleanHtml)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    data class RawHttpResource(
        val mimeType: String,
        val encoding: String?,
        val statusCode: Int,
        val reasonPhrase: String,
        val bytes: ByteArray
    )

    fun fetchAuthenticatedResourceSync(url: String): RawHttpResource? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "*/*")
                .build()
            client.newCall(request).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val contentType = response.header("Content-Type") ?: "application/octet-stream"
                val mimeType = contentType.substringBefore(';').trim().ifBlank { "application/octet-stream" }
                val charset = contentType
                    .split(';')
                    .drop(1)
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("charset=", ignoreCase = true) }
                    ?.substringAfter('=')
                    ?.trim()
                RawHttpResource(
                    mimeType = mimeType,
                    encoding = charset,
                    statusCode = response.code,
                    reasonPhrase = response.message.ifBlank { "OK" },
                    bytes = bytes
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getCommits(owner: String, repo: String, ref: String = "main", page: Int = 1, limit: Int = 30): Result<List<CommitSummary>> = withContext(Dispatchers.IO) {
        get("$apiRoot/repos/$owner/$repo/commits?sha=$ref&page=$page&limit=$limit")
    }

    fun getArchiveDownloadUrl(owner: String, repo: String, ref: String = "main"): String {
        return "$cleanBaseUrl/$owner/$repo/archive/$ref.zip"
    }

    suspend fun getDirectoryContents(owner: String, repo: String, path: String = "", ref: String = "main"): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        val cleanPath = path.trim('/')
        val endpoint = if (cleanPath.isEmpty()) {
            "$apiRoot/repos/$owner/$repo/contents?ref=$ref"
        } else {
            "$apiRoot/repos/$owner/$repo/contents/$cleanPath?ref=$ref"
        }
        get(endpoint)
    }

    suspend fun getRawFileContent(owner: String, repo: String, path: String, ref: String = "main"): Result<String> = withContext(Dispatchers.IO) {
        try {
            val url = "$apiRoot/repos/$owner/$repo/raw/${path.trim('/')}?ref=$ref"
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Result.failure(IOException("HTTP ${response.code}: ${response.message}"))
                } else {
                    Result.success(response.body?.string() ?: "")
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private inline fun <reified T> get(url: String): Result<T> {
        return try {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Result.failure(IOException("Server error ${response.code}: ${response.message}"))
                } else {
                    val body = response.body?.string() ?: ""
                    Result.success(json.decodeFromString<T>(body))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        private val SCRIPT_TAG_REGEX = Regex(
            pattern = "<script\\b[^>]*>[\\s\\S]*?</script>",
            options = setOf(RegexOption.IGNORE_CASE)
        )

        private val LATEX_ENV_START_REGEX = Regex(
            pattern = "^\\\\begin\\{(equation\\*?|align\\*?|aligned|gather\\*?|multline\\*?)\\}"
        )

        /**
         * Normalizes multi-line `$$...$$`, `\[...\]`, and bare LaTeX math environments
         * outside fenced code blocks into fenced ```math blocks so Forgejo's Goldmark
         * preserves backslashes (`\\`, `\_`, etc.) and emits `<code class="... language-math display">`.
         */
        fun preprocessMathBlocks(markdown: String): String {
            val lines = markdown.lines()
            val out = StringBuilder(markdown.length + 64)
            var inCodeFence = false
            var fenceChar = '`'
            var fenceLen = 0

            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                val trimmed = line.trim()

                // Track fenced code blocks (``` or ~~~)
                if (!inCodeFence) {
                    val leadingFence = trimmed.takeWhile { it == '`' || it == '~' }
                    if (leadingFence.length >= 3 && leadingFence.all { it == leadingFence[0] }) {
                        inCodeFence = true
                        fenceChar = leadingFence[0]
                        fenceLen = leadingFence.length
                        out.append(line).append('\n')
                        i++
                        continue
                    }
                } else {
                    val leadingFence = trimmed.takeWhile { it == fenceChar }
                    if (leadingFence.length >= fenceLen && trimmed.all { it == fenceChar }) {
                        inCodeFence = false
                    }
                    out.append(line).append('\n')
                    i++
                    continue
                }

                // Single-line standalone $$...$$
                if (trimmed.startsWith("$$") && trimmed.endsWith("$$") && trimmed.length > 4) {
                    val expr = trimmed.substring(2, trimmed.length - 2).trim()
                    out.append("```math\n").append(expr).append("\n```\n")
                    i++
                    continue
                }

                // Multi-line $$ ... $$
                if (trimmed == "$$" || (trimmed.startsWith("$$") && !trimmed.substring(2).contains("$$"))) {
                    val mathLines = mutableListOf<String>()
                    val firstRemainder = trimmed.removePrefix("$$").trim()
                    if (firstRemainder.isNotEmpty()) mathLines.add(firstRemainder)

                    var j = i + 1
                    var closed = false
                    while (j < lines.size) {
                        val t = lines[j].trim()
                        if (t == "$$" || t.endsWith("$$")) {
                            val before = t.removeSuffix("$$").trim()
                            if (before.isNotEmpty()) mathLines.add(before)
                            closed = true
                            break
                        }
                        mathLines.add(lines[j])
                        j++
                    }

                    if (closed) {
                        out.append("```math\n")
                        out.append(mathLines.joinToString("\n"))
                        out.append("\n```\n")
                        i = j + 1
                        continue
                    }
                }

                // Single-line standalone \[...\]
                if (trimmed.startsWith("\\[") && trimmed.endsWith("\\]") && trimmed.length > 4) {
                    val expr = trimmed.substring(2, trimmed.length - 2).trim()
                    out.append("```math\n").append(expr).append("\n```\n")
                    i++
                    continue
                }

                // Multi-line \[ ... \]
                if (trimmed == "\\[" || (trimmed.startsWith("\\[") && !trimmed.contains("\\]"))) {
                    val mathLines = mutableListOf<String>()
                    val firstRemainder = trimmed.removePrefix("\\[").trim()
                    if (firstRemainder.isNotEmpty()) mathLines.add(firstRemainder)

                    var j = i + 1
                    var closed = false
                    while (j < lines.size) {
                        val t = lines[j].trim()
                        if (t == "\\]" || t.endsWith("\\]")) {
                            val before = t.removeSuffix("\\]").trim()
                            if (before.isNotEmpty()) mathLines.add(before)
                            closed = true
                            break
                        }
                        mathLines.add(lines[j])
                        j++
                    }

                    if (closed) {
                        out.append("```math\n")
                        out.append(mathLines.joinToString("\n"))
                        out.append("\n```\n")
                        i = j + 1
                        continue
                    }
                }

                // Bare top-level \begin{equation|align|gather|multline}...\end{...}
                val envMatch = LATEX_ENV_START_REGEX.find(trimmed)
                if (envMatch != null) {
                    val envName = envMatch.groupValues[1]
                    val endTag = "\\end{$envName}"
                    if (trimmed.contains(endTag)) {
                        out.append("```math\n").append(trimmed).append("\n```\n")
                        i++
                        continue
                    }
                    val mathLines = mutableListOf(line)
                    var j = i + 1
                    var closed = false
                    while (j < lines.size) {
                        mathLines.add(lines[j])
                        if (lines[j].trim().contains(endTag)) {
                            closed = true
                            break
                        }
                        j++
                    }
                    if (closed) {
                        out.append("```math\n")
                        out.append(mathLines.joinToString("\n"))
                        out.append("\n```\n")
                        i = j + 1
                        continue
                    }
                }

                out.append(line).append('\n')
                i++
            }

            return out.toString()
        }
    }
}
