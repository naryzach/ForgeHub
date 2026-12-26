package com.naryzach.forgehub

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Credentials
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

const val README = """# Quire

A **quiet** reader with `Kotlin` inside. See the [guide](https://example.com/guide) and [the notes](docs/notes.md).

## Install

1. Download the newest APK
2. Open it on the phone

> Only for people who like to read, and for everybody who has a long evening in front of them.

- one
- two
    - and a half

```kotlin
fun main() = println("Hello")
```

---
Made by *hand*.
"""

/** A pretend Forgejo on this computer that knows one user, "ada" with the password "secret". */
class FakeForgejo : AutoCloseable {
    private val server = MockWebServer()
    val url: String get() = server.url("/").toString().trimEnd('/')

    /** The name the server has for itself, which is not the one the app uses. */
    val publicUrl = "https://git.example.com"
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile var token = "t0ken"
    @Volatile var asksForCode = false
    @Volatile var rendersMarkdown = true
    /** Paths that fail until they are removed. */
    val broken = CopyOnWriteArrayList<String>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return answer(request)
            }
        }
        server.start()
    }

    override fun close() = server.shutdown()

    fun asked(path: String) = requests.filter { it.requestUrl!!.encodedPath == path }

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath.removePrefix("/api/v1")
        fun parameter(name: String) = request.requestUrl!!.queryParameter(name)
        if (path in broken) return MockResponse().setResponseCode(500)
        if (path == "/version") return json("""{"version":"17.0.1+gitea-1.22.0"}""")
        if (path == "/users/ada/tokens") return newToken(request)
        if (request.getHeader("Authorization") != "token $token") return problem(401, "invalid username, password or token")
        val all = repositories()
        val repoPath = path.removePrefix("/repos/").split('/').take(2).joinToString("/")
        val rest = path.removePrefix("/repos/$repoPath")
        return when {
            path == "/user" -> json("""{"id":1,"login":"ada","full_name":"Ada Lovelace"}""")
            path == "/user/repos" -> page(all.filter { it["mine"] == JsonPrimitive(true) }, parameter("page"))
            path == "/repos/search" -> {
                val q = parameter("q").orEmpty()
                val found = all.filter { q in it["name"].toString() }
                json(buildJsonObject { put("ok", true); put("data", buildJsonArray { found.forEach { add(it) } }) }.toString()).addHeader("X-Total-Count", found.size)
            }
            path == "/markup" -> if (rendersMarkdown) html() else MockResponse().setResponseCode(500)
            repoPath == "ada/empty" && rest == "" -> json(all.first { it["name"] == JsonPrimitive("empty") }.toString())
            repoPath != "ada/quire" -> problem(404, "GetUserByName")
            rest == "" -> json(all.first { it["name"] == JsonPrimitive("quire") }.toString())
            rest == "/branches" -> json("""[{"name":"main"},{"name":"feature/night-mode"}]""").addHeader("X-Total-Count", 2)
            rest == "/releases" -> page(releases(), parameter("page"))
            rest == "/issues" -> page(if (parameter("state") == "open") issues() else emptyList(), parameter("page"))
            rest == "/pulls" -> page(if (parameter("state") == "open") emptyList() else pulls(), parameter("page"))
            rest == "/commits" -> page(commits(parameter("sha")!!), parameter("page"))
            rest == "/contents" -> json(folder(parameter("ref")!!))
            rest == "/contents/docs" -> json("""[{"name":"notes.md","path":"docs/notes.md","type":"file","size":900}]""")
            rest == "/raw/README.md" || rest == "/raw/docs/notes.md" -> MockResponse().setBody(README)
            rest == "/raw/src/Main%20%231.kt" || rest == "/raw/Main%20%231.kt" -> MockResponse().setBody("package quire\r\n\r\nfun main() {\r\n    println(\"${"a long line ".repeat(12)}\")\r\n}\r\n")
            rest == "/raw/data.db" -> MockResponse().setBody(Buffer().write(byteArrayOf(1, 0, 2, 0)))
            rest == "/raw/huge.log" -> MockResponse().setBody("x".repeat(1_000_001))
            rest == "/media/logo.png" || rest == "/media/docs/logo.png" -> MockResponse().setBody(Buffer().write(picture())).setHeader("Content-Type", "image/png")
            else -> problem(404, "The target couldn't be found.")
        }
    }

    private fun newToken(request: RecordedRequest): MockResponse = when {
        request.getHeader("Authorization") != Credentials.basic("ada", "secret") -> problem(401, "invalid username, password or token")
        asksForCode && request.getHeader("X-Forgejo-OTP") != "123456" ->
            problem(401, if (request.getHeader("X-Forgejo-OTP") == null) "Only signed in user is allowed to call APIs. OTP required" else "invalid provided OTP")
                .setHeader("X-Forgejo-OTP", "required")
        else -> json("""{"id":9,"name":"ForgeHub","sha1":"$token"}""").setResponseCode(201)
    }

    private fun json(text: String) = MockResponse().setHeader("Content-Type", "application/json;charset=utf-8").setBody(text)

    private fun problem(code: Int, message: String) = json("""{"message":"$message","url":"$publicUrl/api/swagger"}""").setResponseCode(code)

    /** The server has its own limit: 30 entries per page, whatever was asked for. */
    private fun page(all: List<JsonObject>, page: String?): MockResponse {
        val part = all.drop((page!!.toInt() - 1) * 30).take(30)
        return json(buildJsonArray { part.forEach { add(it) } }.toString()).addHeader("X-Total-Count", all.size)
    }

    private fun html() = MockResponse().setHeader("Content-Type", "text/html").setBody(
        """<h1 id="user-content-quire">Quire</h1><p>A <strong>quiet</strong> reader. <a href="#install">Install</a>
        <img src="/ada/quire/media/branch/main/logo.png" loading="lazy"></p><h2 id="user-content-install">Install</h2>
        <script defer src="https://static.example.com/beacon.min.js"></script>"""
    )

    private fun repository(id: Int, owner: String, name: String, description: String, more: (kotlinx.serialization.json.JsonObjectBuilder) -> Unit = {}) = buildJsonObject {
        put("id", id)
        put("name", name)
        put("full_name", "$owner/$name")
        put("description", description)
        put("default_branch", "main")
        put("html_url", "$publicUrl/$owner/$name")
        put("clone_url", "$publicUrl/$owner/$name.git")
        put("created_at", "2025-01-${10 + id % 15}T09:00:00Z")
        put("updated_at", "2026-0${1 + id % 6}-${10 + id % 15}T09:00:00+02:00")
        put("mine", true)
        putJsonObject("owner") { put("id", owner.length); put("login", owner) }
        more(this)
    }

    private fun repositories(): List<JsonObject> = listOf(
        repository(1, "ada", "quire", "Reads books on the phone and on the desktop, keeps the place in both, and never asks for an account.") {
            it.put("private", true); it.put("release_counter", 35); it.put("open_issues_count", 32); it.put("open_pr_counter", 0); it.put("stars_count", 12)
            it.put("forks_count", 1); it.put("updated_at", "2026-12-20T09:00:00Z")
        },
        repository(2, "ada", "laboratory-manager-desktop-edition", "") { it.put("fork", true); it.put("release_counter", 1); it.put("updated_at", "2026-12-19T09:00:00Z") },
        repository(3, "workshop", "tools", "Shared scripts") { it.put("updated_at", "2026-12-18T09:00:00Z") },
        repository(4, "ada", "empty", "Nothing here yet") { it.put("empty", true); it.put("updated_at", "2026-12-17T09:00:00Z") },
        repository(5, "grace", "quire-themes", "Colors for Quire") { it.put("mine", false) }
    ) + (6..75).map { repository(it, "ada", "project-$it", "Number $it") }

    private fun releases() = (35 downTo 1).map { n ->
        buildJsonObject {
            put("id", n)
            put("tag_name", "v1.$n.0")
            put("name", if (n == 35) "Quire 1.$n.0 with a new page for the settings" else "")
            put("body", if (n == 34) (1..20).joinToString("\n") { "- Change **$it** in this version" } else "Small corrections, see [the list](https://example.com/list).")
            put("draft", n == 35)
            put("prerelease", n == 33)
            put("published_at", "2026-10-01T08:00:00Z")
            putJsonObject("author") { put("login", "ada") }
            putJsonArray("assets") {
                add(buildJsonObject {
                    put("id", n); put("name", "Quire-1.$n.0-universal-release.apk"); put("size", 12_345_678); put("download_count", 1)
                    put("browser_download_url", "$publicUrl/ada/quire/releases/download/v1.$n.0/Quire-1.$n.0-universal-release.apk")
                })
                add(buildJsonObject { put("id", 1000 + n); put("name", "SHA256SUMS"); put("size", 512); put("browser_download_url", "https://files.example.org/SHA256SUMS") })
            }
        }
    }

    private fun issues() = (32 downTo 1).map { n ->
        buildJsonObject {
            put("id", n); put("number", n); put("state", "open"); put("comments", if (n == 32) 1 else 0); put("created_at", "2026-11-02T08:00:00Z")
            put("title", if (n == 32) "The page turns twice when the phone is held in landscape and the volume keys are used" else "Wish number $n")
            put("html_url", "$publicUrl/ada/quire/issues/$n")
            putJsonObject("user") { put("login", "grace") }
            putJsonArray("labels") {
                if (n == 32) {
                    add(buildJsonObject { put("id", 1); put("name", "bug"); put("color", "ee0701") })
                    add(buildJsonObject { put("id", 2); put("name", "needs a decision"); put("color", "#fbca04") })
                }
            }
        }
    }

    private fun pulls() = listOf(true, false).mapIndexed { n, isMerged ->
        buildJsonObject {
            put("id", n); put("number", 40 + n); put("state", "closed"); put("merged", isMerged); put("title", if (isMerged) "Night mode" else "Another font")
            put("created_at", "2026-11-05T08:00:00Z"); put("html_url", "$publicUrl/ada/quire/pulls/${40 + n}")
            putJsonObject("user") { put("login", "ada") }
            putJsonObject("head") { put("ref", "feature/night-mode") }
            putJsonObject("base") { put("ref", "main") }
        }
    }

    private fun commits(branch: String) = (1..45).map { n ->
        buildJsonObject {
            put("sha", "%040x".format(n * 7919L * 104729L))
            put("html_url", "$publicUrl/ada/quire/commit/$n")
            putJsonObject("commit") {
                put("message", "Change $n on $branch\n\nWith a longer text below.")
                putJsonObject("author") { put("name", "Ada Lovelace"); put("date", "2026-11-20T10:00:00Z") }
            }
        }
    }

    private fun folder(branch: String): String {
        fun entry(name: String, type: String = "file", size: Int = 0, more: String = "") = """{"name":"$name","path":"$name","type":"$type","size":$size$more}"""
        val files = listOf(
            entry("README.md", size = 700), entry("docs", "dir"), entry("Main #1.kt", size = 300), entry("logo.png", size = 2048), entry("data.db", size = 4),
            entry("huge.log", size = 1_000_001), entry("current", "symlink", more = ""","target":"docs/notes.md""""), entry("katex", "submodule")
        )
        return (if (branch == "main") files else files + entry("Night.kt", size = 10)).joinToString(",", "[", "]")
    }

    companion object {
        fun picture(): ByteArray {
            val bitmap = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply { drawColor(Color.rgb(30, 90, 160)); drawCircle(300f, 150f, 90f, Paint().apply { color = Color.WHITE }) }
            return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
    }
}
