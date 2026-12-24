package com.naryzach.forgehub

import android.app.Application
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.activity.ComponentDialog
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.naryzach.forgehub.data.model.User
import com.naryzach.forgehub.data.storage.AuthPreferences
import com.naryzach.forgehub.ui.components.buildHtmlDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowDownloadManager
import java.io.File

/**
 * Opens the app with a pretend Forgejo on this computer and uses it the way a person would. The tests named "pictures"
 * also save a picture of every screen in `build/screens`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-night-xhdpi")
class ScreensTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val context: Application get() = ApplicationProvider.getApplicationContext()
    private val preferences get() = AuthPreferences(context)
    private var scenario: ActivityScenario<MainActivity>? = null
    private val server = FakeForgejo()

    /** All tests here run in one process, in which the app opens its file only once. */
    @Before
    fun startEmpty() = runBlocking {
        FakeKeyStore.install()
        preferences.accounts.first().all.forEach { preferences.removeAccount(it.id) }
    }

    @After
    fun close() {
        scenario?.close()
        server.close()
    }

    private fun signedIn() = runBlocking { preferences.save(server.url, "t0ken", User(login = "ada", fullName = "Ada Lovelace")) }

    private fun launch() {
        scenario = ActivityScenario.launch(Intent(context, MainActivity::class.java))
    }

    private fun waitFor(text: String) = waitUntil("\"$text\" is not shown") { isShown(text) }

    private fun waitUntilGone(text: String) = waitUntil("\"$text\" is still shown") { !isShown(text) }

    private fun isShown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitUntil(problem: String, condition: () -> Boolean) {
        try {
            rule.waitUntil(problem, 10_000) {
                rule.waitForIdle()
                condition()
            }
        } catch (e: ComposeTimeoutException) {
            val shown = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
                .flatMap { it.config[SemanticsProperties.Text] }
            throw AssertionError("$problem. On the screen: $shown", e)
        }
    }

    private fun tap(text: String) = rule.onNode(hasText(text) and hasClickAction()).performClick()

    private fun tapIcon(description: String) = rule.onNodeWithContentDescription(description).performClick()

    private fun tab(name: String) = rule.onNode(hasText(name, substring = true) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performScrollTo().performClick()

    private fun scrollTo(text: String) {
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text, substring = true))
    }

    private fun type(field: String, text: String) = rule.onNode(hasSetTextAction() and hasText(field)).performTextReplacement(text)

    private fun back() {
        rule.waitForIdle()
        scenario!!.onActivity { activity ->
            val window = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } as? ComponentDialog
            (window?.onBackPressedDispatcher ?: activity.onBackPressedDispatcher).onBackPressed()
        }
        rule.waitForIdle()
    }

    private fun openRepository(name: String) {
        waitFor("74 repositories")
        scrollTo(name)
        rule.onNode(hasText(name) and hasClickAction()).performClick()
    }

    private val doNotFit = mutableListOf<String>()

    /** Texts that are cut off, or broken in the middle of a word. Ending in an ellipsis is fine, names can be long. */
    private fun textsThatDoNotFit(): List<String> =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
            .filter { SemanticsActions.SetText !in it.config }
            .mapNotNull { node ->
                val input = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }
                    .firstOrNull()?.layoutInput ?: return@mapNotNull null
                val mayEndInDots = input.overflow == TextOverflow.Ellipsis
                // The layout that Compose hands out here was made for more room than the text got, so it is made again.
                val layout = TextMeasurer(input.fontFamilyResolver, input.density, input.layoutDirection)
                    .measure(
                        input.text, input.style, overflow = input.overflow, maxLines = if (mayEndInDots) input.maxLines else Int.MAX_VALUE,
                        constraints = Constraints(maxWidth = node.size.width + 1)
                    )
                val text = input.text.text
                val broken = (0 until layout.lineCount - 1).map { layout.getLineEnd(it) }.any { end ->
                    // Addresses and the like may be longer than a line.
                    val word = text.take(end).takeLastWhile { !it.isWhitespace() } + text.drop(end).takeWhile { !it.isWhitespace() }
                    end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit() && word.length < 24
                }
                text.takeIf { broken || !mayEndInDots && layout.size.height > node.size.height + 2 }
            }

    /** All windows of the app from back to front: the screen, and menus, sheets and questions over it. */
    @Suppress("UNCHECKED_CAST")
    private fun windows(): List<View> {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)!!
        return (global.javaClass.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<View>).toList()
    }

    private fun picture(name: String) {
        rule.waitForIdle()
        doNotFit += textsThatDoNotFit().map { "$name: $it" }
        scenario!!.onActivity { activity ->
            val screen = activity.window.decorView
            val picture = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture)
            screen.draw(canvas)
            windows().filter { it !== screen && it.isShown && it.width > 0 }.forEach { window ->
                val place = window.layoutParams as WindowManager.LayoutParams
                val isMenu = place.type != WindowManager.LayoutParams.TYPE_APPLICATION && place.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION
                canvas.save()
                if (isMenu) {
                    canvas.translate(place.x.toFloat(), place.y.toFloat())
                } else {
                    canvas.drawColor(0x66000000)
                    canvas.translate((screen.width - window.width) / 2f, (screen.height - window.height) / 2f)
                }
                window.draw(canvas)
                canvas.restore()
            }
            val file = File("build/screens/$name.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun picturesOfSigningIn(look: String) {
        launch()
        waitFor("Where are your repositories?")
        picture("$look-01-address")
        type("Address of the server", "my server")
        tap("Continue")
        waitFor("This is not an address")
        picture("$look-02-wrong-address")
        type("Address of the server", server.url)
        tap("Continue")
        waitFor("Version 17.0.1")
        picture("$look-03-password")
        tab("Token")
        waitFor("read:repository")
        picture("$look-04-token")
        tab("Password")
        server.asksForCode = true
        type("User name", "ada")
        type("Password", "secret")
        rule.onNode(hasText("Sign in") and hasClickAction()).performScrollTo().performClick()
        waitFor("Code of your authenticator app")
        type("Code of your authenticator app", "111111")
        rule.onNode(hasText("Sign in") and hasClickAction()).performScrollTo().performClick()
        waitFor("Enter the current code")
        picture("$look-05-code")
        type("Code of your authenticator app", "123456")
        rule.onNode(hasText("Sign in") and hasClickAction()).performScrollTo().performClick()
        waitFor("74 repositories")
    }

    private fun picturesOfTheHomeScreen(look: String) {
        picture("$look-10-home")
        scrollTo("project-9")
        picture("$look-11-home-further")
        tap("Last updated")
        waitFor("Most stars")
        picture("$look-12-order")
        tap("Name (A–Z)")
        waitFor("empty")
        tapIcon("Change the server")
        waitFor("Add server")
        picture("$look-13-servers")
        back()
        waitUntilGone("Add server")
        type("Search on this server", "quire")
        waitFor("grace/quire-themes")
        picture("$look-14-search")
        type("quire", "nonsense")
        waitFor("fits")
        picture("$look-15-nothing-found")
        tapIcon("Clear the search")
        waitFor("74 repositories")
        server.broken += "/user/repos"
        tapIcon("Refresh")
        waitFor("problem of its own")
        picture("$look-16-refresh-failed")
        server.broken.clear()
        tap("Try again")
        waitUntilGone("problem of its own")
    }

    private fun picturesOfARepository(look: String) {
        server.rendersMarkdown = false
        openRepository("quire")
        waitFor("2 files to download")
        waitFor("Only for people who like to read")
        picture("$look-20-overview")
        rule.onNodeWithText("Hello", substring = true).performScrollTo()
        picture("$look-21-overview-end")
        tapIcon("More")
        waitFor("Copy the clone address")
        picture("$look-22-menu")
        tap("Copy the clone address")
        val copied = context.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
        assertEquals("https://git.example.com/ada/quire.git", copied.toString())

        tab("Releases")
        waitFor("a new page for the settings")
        picture("$look-23-releases")
        scrollTo("Read more")
        picture("$look-24-releases-further")
        tab("Code")
        waitFor("Submodule")
        picture("$look-25-files")
        scrollTo("Main #1.kt")
        tap("Main #1.kt")
        waitFor("package quire")
        picture("$look-26-source")
        back()
        scrollTo("logo.png")
        tap("logo.png")
        waitUntil("The picture is not shown") { rule.onAllNodesWithContentDescription("logo.png").fetchSemanticsNodes().isNotEmpty() }
        picture("$look-27-picture")
        back()
        scrollTo("data.db")
        tap("data.db")
        waitFor("This is not a text")
        picture("$look-28-not-a-text")
        back()
        scrollTo("docs")
        tap("docs")
        waitFor("notes.md")
        tap("notes.md")
        waitFor("Only for people")
        picture("$look-29-page")
        tap("Source")
        waitFor("# Quire")
        picture("$look-30-page-source")
        back()
        back()
        waitFor("Submodule")
        tapIcon("Change the branch")
        waitFor("feature/night-mode")
        picture("$look-31-branches")
        tap("feature/night-mode")
        waitFor("Night.kt")
        tap("Commits")
        waitFor("Change 1 on feature/night-mode")
        picture("$look-32-commits")

        tab("Issues")
        waitFor("needs a decision")
        picture("$look-33-issues")
        tap("Closed")
        waitFor("No closed issues")
        tab("Pull requests")
        waitFor("No open pull requests")
        picture("$look-34-no-pull-requests")
        tap("Closed")
        waitFor("Night mode")
        picture("$look-35-pull-requests")
        back()
    }

    private fun picturesOfTheRest(look: String) {
        openRepository("empty")
        waitFor("still empty")
        picture("$look-40-empty-repository")
        back()
        openRepository("laboratory-manager-desktop-edition")
        waitFor("It was deleted or renamed")
        picture("$look-41-repository-is-gone")
        back()
        tapIcon("Settings")
        waitFor("The tokens are encrypted")
        picture("$look-42-settings")
        rule.onAllNodesWithContentDescription("Sign out of", substring = true).onFirst().performClick()
        waitFor("Sign out?")
        picture("$look-43-sign-out")
        tap("Cancel")
        back()
        server.token = "another"
        tapIcon("Refresh")
        waitFor("does not accept the token anymore")
        picture("$look-44-token-is-gone")
        scenario!!.close()
        launch()
        waitFor("does not accept the token anymore")
        picture("$look-45-start-without-a-list")
    }

    private fun pictures(look: String) {
        picturesOfSigningIn(look)
        picturesOfTheHomeScreen(look)
        picturesOfARepository(look)
        picturesOfTheRest(look)
        assertTrue("These texts do not fit:\n" + doNotFit.joinToString("\n"), doNotFit.isEmpty())
    }

    @Test
    fun picturesOnAPhone() = pictures("phone")

    /** A small phone in the light look, with the text set to a larger size. */
    @Test
    @Config(qualifiers = "w340dp-h640dp-port-notnight-xhdpi")
    fun picturesOnASmallPhone() {
        RuntimeEnvironment.setFontScale(1.3f)
        pictures("small")
    }

    /** To be looked at in a browser: Robolectric has no web view that draws. */
    @Test
    fun pagesOfAReadme() {
        val body = checkNotNull(javaClass.getResource("/readme.html")).readText()
        for (isDark in listOf(true, false)) {
            val page = buildHtmlDocument(
                bodyHtml = body, textHex = if (isDark) "#E6EDF3" else "#1F2328", mutedTextHex = if (isDark) "#7D8590" else "#656D76",
                linkHex = if (isDark) "#58A6FF" else "#0969DA", surfaceVariantHex = if (isDark) "#21262D" else "#EAEFF2",
                borderHex = if (isDark) "#262C36" else "#E1E4E8", isDark = isDark
            )
            assertTrue("loading=\"eager\"" in page)
            File("build/screens").mkdirs()
            File("build/screens/readme-${if (isDark) "dark" else "light"}.html").writeText(page)
        }
    }

    @Test
    fun comingBackKeepsTheListAndThePlace() {
        signedIn()
        launch()
        waitFor("74 repositories")
        val requests = server.asked("/api/v1/user/repos").size
        tap("Last updated")
        tap("Name (Z–A)")
        openRepository("workshop/tools")
        back()
        waitFor("workshop/tools")
        rule.onNode(hasText("Name (Z–A)")).assertExists()
        assertEquals(requests, server.asked("/api/v1/user/repos").size)
        scenario!!.recreate() // turning the phone
        waitFor("workshop/tools")
        assertEquals(requests, server.asked("/api/v1/user/repos").size)
    }

    @Test
    fun aSearchAsksOnceForAWord() {
        signedIn()
        launch()
        waitFor("74 repositories")
        listOf("q", "qu", "qui", "quire").forEach { rule.onNode(hasSetTextAction()).performTextReplacement(it) }
        waitFor("grace/quire-themes")
        assertEquals(listOf("quire"), server.asked("/api/v1/repos/search").map { it.requestUrl!!.queryParameter("q") })
    }

    @Test
    fun backLeavesTheFileThenTheFolderThenTheRepository() {
        signedIn()
        launch()
        openRepository("quire")
        waitFor("Latest:")
        tab("Code")
        waitFor("docs")
        tap("docs")
        waitFor("notes.md")
        tap("notes.md")
        waitFor("docs/notes.md")
        scenario!!.recreate()
        waitFor("docs/notes.md")
        back()
        waitUntilGone("docs/notes.md")
        waitFor("notes.md")
        back()
        waitFor("Submodule")
        back()
        waitFor("74 repositories")
        back() // leaves the app, not an empty screen
    }

    @Test
    fun longListsAreReadToTheirEnd() {
        signedIn()
        launch()
        openRepository("quire")
        waitFor("Latest:")
        tab("Releases")
        waitFor("a new page for the settings")
        // The server sends 30 at a time.
        scrollTo("v1.6.0")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(30)
        waitUntil("The second page was not read") { server.asked("/api/v1/repos/ada/quire/releases").size == 2 }
        waitUntil("The first release is not in the list") { runCatching { scrollTo("v1.1.0") }.isSuccess }
        tab("Issues (32)")
        waitFor("The page turns twice")
        scrollTo("Wish number 3")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(30)
        waitUntil("The last issue is not in the list") { runCatching { scrollTo("Wish number 1") }.isSuccess }
    }

    @Test
    fun aDownloadTakesTheTokenOnlyToItsServer() {
        signedIn()
        launch()
        openRepository("quire")
        waitFor("Latest:")
        tapIcon("More")
        tap("Download main as ZIP")
        tab("Releases")
        waitFor("a new page for the settings")
        rule.onAllNodesWithText("Quire-1.35.0-universal-release.apk").onFirst().performClick()
        rule.onAllNodesWithText("SHA256SUMS").onFirst().performClick()
        rule.waitForIdle()

        val manager: ShadowDownloadManager = shadowOf(context.getSystemService(DownloadManager::class.java))
        val downloads = (0L..5L).mapNotNull { manager.getRequest(it) }.map { shadowOf(it) }
        assertEquals(
            listOf(
                "${server.url}/api/v1/repos/ada/quire/archive/main.zip",
                "${server.url}/ada/quire/releases/download/v1.35.0/Quire-1.35.0-universal-release.apk",
                "https://files.example.org/SHA256SUMS"
            ),
            downloads.map { it.uri.toString() }
        )
        assertEquals(listOf("token t0ken", "token t0ken", null), downloads.map { it.requestHeaders.firstOrNull()?.second })
        assertEquals("quire-main.zip", downloads.first().title.toString())
    }

    private fun webView(): WebView? {
        fun find(view: View): WebView? = view as? WebView ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        var found: WebView? = null
        scenario!!.onActivity { found = find(it.window.decorView) }
        return found
    }

    private fun request(address: String) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(address)
        override fun isForMainFrame() = false
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test
    fun aReadmeIsShownAsTheServerRendersIt() {
        signedIn()
        launch()
        openRepository("quire")
        waitUntil("No page is shown") { webView()?.let { shadowOf(it).lastLoadDataWithBaseURL } != null }
        val web = webView()!!
        val page = shadowOf(web).lastLoadDataWithBaseURL
        assertEquals("${server.url}/ada/quire/media/branch/main/", page.baseUrl)
        assertTrue("user-content-install" in page.data)
        assertTrue("beacon" !in page.data)

        fun load(address: String) = runBlocking(Dispatchers.IO) { web.webViewClient.shouldInterceptRequest(web, request(address)) }
        assertEquals("image/png", load("${server.url}/ada/quire/media/branch/main/logo.png")!!.mimeType)
        assertEquals("application/javascript", load("${server.url}/__forgehub_assets__/katex/katex.min.js")!!.mimeType)
        assertNull(load("https://img.example.org/badge.svg"))
        assertNull(load("${server.url}/__forgehub_assets__/katex/../../secret"))

        scenario!!.onActivity { web.webViewClient.shouldOverrideUrlLoading(web, request("${server.publicUrl}/ada/quire/issues/3")) }
        assertEquals("${server.url}/ada/quire/issues/3", shadowOf(context).nextStartedActivity.data.toString())
        scenario!!.onActivity { web.webViewClient.shouldOverrideUrlLoading(web, request("intent://evil")) }
        assertNull(shadowOf(context).nextStartedActivity)

        // The page tells how high it is, and a link to a heading scrolls the screen there.
        val bridge = shadowOf(web).getJavascriptInterface("ForgeHubBridge")
        fun tell(method: String, value: Int) = bridge.javaClass.getMethod(method, Int::class.java).apply { isAccessible = true }.invoke(bridge, value)
        tell("onContentHeight", 5000)
        val density = context.resources.displayMetrics.density
        rule.waitForIdle()
        val frame = web.parent as View // Robolectric's web view itself has no size
        assertEquals((5012 * density).toInt(), frame.height)
        rule.onNodeWithText("Latest:", substring = true).assertIsDisplayed()
        tell("onAnchor", 3000)
        waitUntil("The screen did not scroll") { IntArray(2).also { frame.getLocationInWindow(it) }[1] < -2000 * density }
        tell("onContentHeight", 900_000)
        waitFor("too long for the app")
    }

    @Test
    fun signingOutAsksFirstAndShowsTheNextServer() {
        signedIn()
        runBlocking { preferences.save("http://localhost:1", "x", User(login = "ada")) }
        launch()
        waitFor("does not answer on port 1")
        tapIcon("Settings")
        waitFor("localhost:1")
        tapIcon("Sign out of localhost:1")
        waitFor("Sign out?")
        tap("Sign out")
        waitUntilGone("localhost:1")
        back()
        waitFor("74 repositories")
        tapIcon("Settings")
        rule.onNodeWithContentDescription("Sign out of", substring = true).performClick()
        waitFor("Sign out?")
        tap("Sign out")
        waitFor("Where are your repositories?")
    }

    @Test
    fun aTokenThatIsGoneCanBeReplaced() {
        signedIn()
        server.token = "new"
        launch()
        waitFor("does not accept the token anymore")
        tap("Sign in")
        waitFor("Version 17.0.1") // the address is known
        tab("Token")
        type("Token", "new")
        rule.onNode(hasText("Sign in with the token") and hasClickAction()).performScrollTo().performClick()
        waitFor("74 repositories")
        assertEquals(listOf("new"), runBlocking { preferences.accounts.first().all }.map { it.token })
        back() // leaves the app, not back to the sign-in
    }

    @Test
    fun aTokenThatDoesNotWorkIsNotSaved() {
        launch()
        waitFor("Where are your repositories?")
        type("Address of the server", server.url)
        tap("Continue")
        waitFor("Version 17.0.1")
        tab("Token")
        type("Token", "nonsense")
        rule.onNode(hasText("Sign in with the token") and hasClickAction()).performScrollTo().performClick()
        waitFor("does not accept this token")
        assertTrue(runBlocking { preferences.accounts.first().all }.isEmpty())
        type("Token", " t0ken ")
        rule.onNode(hasText("Sign in with the token") and hasClickAction()).performScrollTo().performClick()
        waitFor("74 repositories")
        val account = runBlocking { preferences.accounts.first().active!! }
        assertEquals("ada" to "t0ken", account.username to account.token)
    }
}
