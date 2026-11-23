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
                .header("Accept", "application/json")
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
        // Try standard README.md
        val primary = getRawFileContent(owner, repo, "README.md", ref)
        if (primary.isSuccess && primary.getOrNull()?.isNotBlank() == true) {
            return@withContext primary
        }

        // Try lowercase readme.md
        val secondary = getRawFileContent(owner, repo, "readme.md", ref)
        if (secondary.isSuccess && secondary.getOrNull()?.isNotBlank() == true) {
            return@withContext secondary
        }

        // Try plain README
        val tertiary = getRawFileContent(owner, repo, "README", ref)
        if (tertiary.isSuccess && tertiary.getOrNull()?.isNotBlank() == true) {
            return@withContext tertiary
        }

        primary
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
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
