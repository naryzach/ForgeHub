package com.naryzach.forgehub

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.naryzach.forgehub.data.api.preprocessMathBlocks
import com.naryzach.forgehub.data.downloader.AssetDownloader
import com.naryzach.forgehub.data.model.RepoSort
import com.naryzach.forgehub.data.model.Repository
import com.naryzach.forgehub.ui.components.parseInlineFormatting
import com.naryzach.forgehub.ui.count
import com.naryzach.forgehub.ui.epochSeconds
import com.naryzach.forgehub.ui.formatDate
import com.naryzach.forgehub.ui.screens.home.order
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class TextsTest {
    @Test
    fun sizes() {
        Locale.setDefault(Locale.US)
        assertEquals(listOf("0 B", "512 B", "1.0 KB", "11.8 MB", "3.0 GB"), listOf(-1L, 512L, 1024L, 12_345_678L, 3L shl 30).map(AssetDownloader::formatFileSize))
    }

    @Test
    fun namesOfDownloads() {
        assertEquals("quire-feature-night-mode.zip", AssetDownloader.safeFileName("quire-feature/night-mode.zip"))
        assertEquals("-..-secret", AssetDownloader.safeFileName("../../secret"))
        assertEquals("download", AssetDownloader.safeFileName(" .."))
    }

    @Test
    fun dates() {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        assertEquals("Dec\u00A023,\u00A02026", formatDate("2026-12-24T03:00:00Z"))
        assertEquals("Dec\u00A024,\u00A02026", formatDate("2026-12-24T13:00:00+02:00"))
        assertEquals(listOf("", "", "", ""), listOf(null, "", "soon", "0001-01-01T00:00:00Z").map(::formatDate))
        assertEquals(epochSeconds("2026-12-24T11:00:00Z"), epochSeconds("2026-12-24T13:00:00+02:00"))
    }

    @Test
    fun numbers() {
        assertEquals(listOf("0 files", "1 file", "2 files"), listOf(0, 1, 2).map { count(it, "file") })
        assertEquals("2 repositories", count(2, "repository", "repositories"))
    }

    @Test
    fun orders() {
        val repos = listOf(
            Repository(id = 1, name = "beta", updatedAt = "2026-01-01T00:00:00Z", createdAt = "2025-06-01T00:00:00Z", starsCount = 5),
            Repository(id = 2, name = "Alpha", updatedAt = "2026-01-01T01:00:00+02:00", createdAt = "2025-01-01T00:00:00Z", releaseCount = 3),
            Repository(id = 3, name = "gamma")
        )
        fun by(sort: RepoSort) = repos.sortedWith(sort.order()).map { it.id }
        assertEquals(listOf(1L, 2L, 3L), by(RepoSort.RECENTLY_UPDATED))
        assertEquals(listOf(2L, 1L, 3L), by(RepoSort.NAME_ASC))
        assertEquals(listOf(3L, 1L, 2L), by(RepoSort.NAME_DESC))
        assertEquals(listOf(1L, 2L, 3L), by(RepoSort.NEWEST))
        assertEquals(listOf(2L, 1L, 3L), by(RepoSort.OLDEST))
        assertEquals(listOf(1L, 2L, 3L), by(RepoSort.MOST_STARS))
        assertEquals(listOf(2L, 1L, 3L), by(RepoSort.MOST_RELEASES))
    }

    @Test
    fun simpleFormatting() {
        val text = parseInlineFormatting("**Bold** and *soft*, `a*b*c`, 2 * 3 * 4, [guide](https://example.com/a), ![logo](x.png) [here](docs/a.md \"A\") [1] (no)")
        assertEquals("Bold and soft, a*b*c, 2 * 3 * 4, guide, logo here [1] (no)", text.text)
        assertEquals(listOf("Bold"), text.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }.map { text.text.substring(it.start, it.end) })
        assertEquals(listOf("soft"), text.spanStyles.filter { it.item.fontStyle == FontStyle.Italic }.map { text.text.substring(it.start, it.end) })
        assertEquals(listOf("https://example.com/a"), text.getLinkAnnotations(0, text.length).map { (it.item as LinkAnnotation.Url).url })
        assertEquals("a ** b * c ` d [", parseInlineFormatting("a ** b * c ` d [").text)
    }

    @Test
    fun formulasSurviveTheServer() {
        val changed = preprocessMathBlocks("Text\n\$\$\na \\\\ b\n\$\$\n```\n\$\$\nnot this\n\$\$\n```\n")
        assertEquals("Text\n```math\na \\\\ b\n```\n```\n\$\$\nnot this\n\$\$\n```", changed.replace(Regex("\n{2,}"), "\n").trim())
    }
}
