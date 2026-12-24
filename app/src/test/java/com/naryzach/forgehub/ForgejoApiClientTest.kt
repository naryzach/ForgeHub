package com.naryzach.forgehub

import com.naryzach.forgehub.data.api.FileContent
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.api.ForgejoException
import com.naryzach.forgehub.data.api.parseServerUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class ForgejoApiClientTest {
    private val server = FakeForgejo()
    private val client = ForgejoApiClient(server.url, "t0ken")

    @After
    fun close() = server.close()

    private fun lastUrl() = server.requests.last().requestUrl!!

    private fun problem(result: Result<*>) = (result.exceptionOrNull() as ForgejoException).message!!

    @Test
    fun addressesAsPeopleTypeThem() {
        assertEquals("https://git.example.com/", parseServerUrl(" git.example.com/ ").toString())
        assertEquals("http://nas:3000/", parseServerUrl("http://nas:3000").toString())
        assertEquals("https://example.com/forgejo", parseServerUrl("https://example.com/forgejo/?a=b#c").toString())
        assertNull(parseServerUrl(""))
        assertNull(parseServerUrl("my server"))
        assertNull(parseServerUrl("ftp://example.com"))
    }

    @Test
    fun readsAllPagesOfTheRepositories() = runBlocking {
        val repos = client.getAllUserRepos().getOrThrow()
        assertEquals(74, repos.size)
        assertEquals(74, repos.distinctBy { it.id }.size)
        assertEquals(listOf("1", "2", "3"), server.requests.map { it.requestUrl!!.queryParameter("page") })
    }

    @Test
    fun namesWithSpecialCharactersArriveAsTheyAre() = runBlocking {
        assertTrue(client.getFile("ada", "quire", "Main #1.kt", "feature/night-mode").getOrThrow() is FileContent.Text)
        assertEquals("/api/v1/repos/ada/quire/raw/Main%20%231.kt", lastUrl().encodedPath)
        assertEquals("feature/night-mode", lastUrl().queryParameter("ref"))
        client.searchRepos("c++ & more").getOrThrow()
        assertEquals("c++ & more", lastUrl().queryParameter("q"))
        assertEquals("${server.url}/api/v1/repos/ada/quire/archive/feature/night%20%25.zip", client.archiveUrl("ada", "quire", "feature/night %"))
    }

    @Test
    fun aFileIsATextAPictureOrSomethingElse() = runBlocking {
        suspend fun file(path: String) = client.getFile("ada", "quire", path, "main").getOrThrow()
        assertEquals(README, (file("README.md") as FileContent.Text).text)
        assertTrue(file("data.db") is FileContent.Binary)
        assertTrue(file("huge.log") is FileContent.TooLarge)
        assertArrayEquals(FakeForgejo.picture(), (file("logo.png") as FileContent.Picture).bytes)
    }

    @Test
    fun signingInMakesATokenThatCanOnlyRead() = runBlocking {
        val newcomer = ForgejoApiClient(server.url, "")
        assertEquals("17.0.1+gitea-1.22.0", newcomer.getVersion().getOrThrow())
        assertEquals("t0ken", newcomer.createAccessToken("ada", "secret", "", "ForgeHub").getOrThrow().sha1)
        assertEquals("""{"name":"ForgeHub","scopes":["read:repository","read:user","read:issue"]}""", server.requests.last().body.readUtf8())

        server.asksForCode = true
        val asked = newcomer.createAccessToken("ada", "secret", "", "ForgeHub").exceptionOrNull() as ForgejoException
        assertTrue(asked.needsCode)
        assertEquals("t0ken", newcomer.createAccessToken("ada", "secret", "123 456", "ForgeHub").getOrThrow().sha1)
        val wrong = newcomer.createAccessToken("ada", "wrong", "", "ForgeHub").exceptionOrNull() as ForgejoException
        assertEquals(false, wrong.needsCode)
        assertTrue(wrong.message!!.startsWith("The user name or the password is wrong"))
    }

    @Test
    fun problemsAreToldInWords() = runBlocking {
        assertTrue(problem(ForgejoApiClient(server.url, "old").getCurrentUser()).contains("does not accept the token anymore"))
        assertTrue(problem(client.getRepo("ada", "gone")).startsWith("Not found"))
        server.broken += "/user"
        assertTrue(problem(client.getCurrentUser()).contains("has a problem of its own (HTTP 500)"))
        assertTrue(problem(ForgejoApiClient("http://no-such-server.invalid", "").getVersion()).contains("was not found"))
        val port = ServerSocket(0).use { it.localPort }
        assertTrue(problem(ForgejoApiClient("http://localhost:$port", "").getVersion()).contains("does not answer on port $port"))
        // The address was typed without "http://". This is what a server without a certificate answers then.
        ServerSocket(0).use { plain ->
            thread {
                plain.accept().use { it.getInputStream().read(); it.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()) }
            }
            val message = problem(ForgejoApiClient("https://localhost:${plain.localPort}", "").getVersion())
            assertTrue(message, message.contains("start its address with http://"))
        }
    }

    @Test
    fun anotherWebPageIsNotAForgejo() = runBlocking {
        MockWebServer().use { other ->
            other.enqueue(MockResponse().setBody("<html>Hello</html>"))
            other.enqueue(MockResponse().setResponseCode(404))
            other.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"Only signed in user is allowed to call APIs."}"""))
            other.start()
            val client = ForgejoApiClient(other.url("/").toString(), "")
            repeat(2) { assertEquals("There is no Forgejo or Gitea at this address.", problem(client.getVersion())) }
            // This one only does not talk to strangers.
            assertEquals("", client.getVersion().getOrThrow())
        }
    }

    @Test
    fun aRequestEndsWhenNobodyWaitsForIt() = runBlocking {
        MockWebServer().use { slow ->
            slow.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            slow.start()
            val answer = async { ForgejoApiClient(slow.url("/").toString(), "").getCurrentUser() }
            delay(200)
            answer.cancel()
            withTimeout(2_000) { answer.join() }
            assertTrue(answer.isCancelled)
        }
    }

    @Test
    fun theTokenOnlyGoesToItsOwnServer() {
        val client = ForgejoApiClient("https://git.example.com", "t0ken")
        assertEquals("t0ken", client.tokenFor("https://git.example.com/ada/quire/releases/download/v1/a.apk"))
        assertNull(client.tokenFor("http://git.example.com/ada/quire/releases/download/v1/a.apk"))
        assertNull(client.tokenFor("https://git.example.com:8443/a.apk"))
        assertNull(client.tokenFor("https://git.example.com.evil.org/a.apk"))
        assertNull(client.tokenFor("not an address"))
        assertNull(this.client.fetchPicture("https://img.example.org/badge.svg", "${server.publicUrl}/ada/quire", "main"))
        assertEquals(0, server.requests.size)
    }

    @Test
    fun linksAreOpenedAtTheAddressTheUserSignedInWith() {
        val vpn = ForgejoApiClient("http://nas:3000/git", "t0ken")
        val page = "https://git.example.com/ada/quire"
        assertEquals("http://nas:3000/git/ada/quire/issues/3?a=b", vpn.onThisServer("https://git.example.com/ada/quire/issues/3?a=b", page))
        assertEquals("https://elsewhere.org/ada", vpn.onThisServer("https://elsewhere.org/ada", page))
        assertEquals("https://git.example.com/x", ForgejoApiClient("https://git.example.com", "").onThisServer("https://git.example.com/x", page))
        assertEquals("http://nas:3000/git/ada/quire/media/branch/feature/x/docs/", vpn.baseUrl("ada", "quire", "feature/x", "docs"))
    }

    @Test
    fun picturesOfAReadmeComeFromTheApi() {
        val page = "${server.publicUrl}/ada/quire"
        val picture = client.fetchPicture("${server.publicUrl}/ada/quire/media/branch/feature/night-mode/docs/logo.png", page, "feature/night-mode")!!
        assertEquals("image/png", picture.mimeType)
        assertEquals("/api/v1/repos/ada/quire/media/docs/logo.png", lastUrl().encodedPath)
        assertEquals("feature/night-mode", lastUrl().queryParameter("ref"))
        assertEquals("token t0ken", server.requests.last().getHeader("Authorization"))
        assertEquals(404, client.fetchPicture("${server.url}/ada/quire/raw/tag/v1/none.png", page, "main")!!.statusCode)
        assertEquals("v1", lastUrl().queryParameter("ref"))
    }

    @Test
    fun aScriptOfAProxyIsRemovedFromTheReadme() = runBlocking {
        val html = client.renderMarkup("# Quire", "ada", "quire", "main", "docs/notes.md").getOrThrow()
        assertTrue("Install" in html)
        assertTrue(html, "script" !in html && "beacon" !in html)
        assertEquals("""{"Text":"# Quire\n","Mode":"file","Context":"/ada/quire","BranchPath":"branch/main/docs","FilePath":"notes.md","Wiki":false}""", server.requests.last().body.readUtf8())
    }
}
