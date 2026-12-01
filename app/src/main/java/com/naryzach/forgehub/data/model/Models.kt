package com.naryzach.forgehub.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class User(
    val id: Long = 0,
    val login: String = "",
    @SerialName("full_name") val fullName: String? = null,
    val email: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null
)

@Serializable
data class Repository(
    val id: Long = 0,
    val name: String = "",
    @SerialName("full_name") val fullName: String = "",
    val description: String? = null,
    val private: Boolean = false,
    val fork: Boolean = false,
    @SerialName("stars_count") val starsCount: Int = 0,
    @SerialName("forks_count") val forksCount: Int = 0,
    @SerialName("watchers_count") val watchersCount: Int = 0,
    @SerialName("open_issues_count") val openIssuesCount: Int = 0,
    @SerialName("open_pr_counter") val openPrCount: Int = 0,
    @SerialName("release_counter") val releaseCount: Int = 0,
    @SerialName("default_branch") val defaultBranch: String = "main",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val owner: User? = null
)

@Serializable
data class SearchRepoResponse(
    val ok: Boolean = true,
    val data: List<Repository> = emptyList()
)

@Serializable
data class Release(
    val id: Long = 0,
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("target_commitish") val targetCommitish: String? = null,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val author: User? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<ReleaseAsset> = emptyList(),
    @SerialName("tarball_url") val tarballUrl: String? = null,
    @SerialName("zipball_url") val zipballUrl: String? = null
)

@Serializable
data class ReleaseAsset(
    val id: Long = 0,
    val name: String = "",
    val size: Long = 0,
    @SerialName("download_count") val downloadCount: Long = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("browser_download_url") val browserDownloadUrl: String = ""
)

@Serializable
data class Issue(
    val id: Long = 0,
    val number: Long = 0,
    val title: String = "",
    val body: String? = null,
    val state: String = "open",
    val user: User? = null,
    val comments: Int = 0,
    val labels: List<Label> = emptyList(),
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("html_url") val htmlUrl: String = ""
)

@Serializable
data class PullRequest(
    val id: Long = 0,
    val number: Long = 0,
    val title: String = "",
    val body: String? = null,
    val state: String = "open",
    val user: User? = null,
    val comments: Int = 0,
    val labels: List<Label> = emptyList(),
    val head: PrBranch? = null,
    val base: PrBranch? = null,
    val merged: Boolean = false,
    @SerialName("merged_at") val mergedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("html_url") val htmlUrl: String = ""
)

@Serializable
data class PrBranch(
    val label: String = "",
    val ref: String = "",
    val sha: String = ""
)

@Serializable
data class Label(
    val id: Long = 0,
    val name: String = "",
    val color: String = "888888",
    val description: String? = null
)

@Serializable
data class Branch(
    val name: String = ""
)

@Serializable
data class Tag(
    val name: String = "",
    val message: String? = null
)

@Serializable
data class FileEntry(
    val name: String = "",
    val path: String = "",
    val sha: String = "",
    val type: String = "file", // "file", "dir", "submodule", "symlink"
    val size: Long = 0,
    val content: String? = null,
    val encoding: String? = null,
    @SerialName("download_url") val downloadUrl: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null
)

@Serializable
data class CreateTokenRequest(
    val name: String,
    val scopes: List<String> = listOf("read:repository", "read:user")
)

@Serializable
data class CreatedTokenResponse(
    val id: Long = 0,
    val name: String = "",
    val sha1: String = "",
    @SerialName("token_last_eight") val tokenLastEight: String? = null,
    val scopes: List<String> = emptyList()
)

@Serializable
data class ServerAccount(
    val id: String = java.util.UUID.randomUUID().toString(),
    val serverUrl: String,
    val token: String,
    val username: String,
    val fullName: String? = null,
    val avatarUrl: String? = null
) {
    val cleanServerUrl: String get() = serverUrl.trim().trimEnd('/')
    val hostDisplayName: String get() = cleanServerUrl.removePrefix("https://").removePrefix("http://")
}

enum class RepoSort(val displayName: String) {
    RECENTLY_UPDATED("Recently Updated"),
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    NEWEST("Newest Created"),
    OLDEST("Oldest Created"),
    MOST_STARS("Most Stars"),
    MOST_RELEASES("Most Releases")
}

@Serializable
data class CommitSummary(
    val sha: String = "",
    val commit: CommitDetails? = null,
    val author: User? = null,
    @SerialName("html_url") val htmlUrl: String? = null
)

@Serializable
data class CommitDetails(
    val message: String = "",
    val author: CommitAuthor? = null
)

@Serializable
data class CommitAuthor(
    val name: String = "",
    val email: String = "",
    val date: String = ""
)

@Serializable
data class MarkupRequest(
    @SerialName("Text") val text: String,
    @SerialName("Mode") val mode: String = "file",
    @SerialName("Context") val context: String = "",
    @SerialName("BranchPath") val branchPath: String = "",
    @SerialName("FilePath") val filePath: String = "README.md",
    @SerialName("Wiki") val wiki: Boolean = false
)

data class ReadmeResult(
    val fileName: String,
    val path: String,
    val content: String
)

