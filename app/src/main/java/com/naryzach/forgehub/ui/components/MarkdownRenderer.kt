package com.naryzach.forgehub.ui.components

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.model.Document
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

private const val ASSET_PREFIX = "/__forgehub_assets__/katex/"

/** Compose cannot measure anything much higher than this many pixels. */
private const val MAX_HEIGHT_PX = 200_000

private val LAZY_LOADING_ATTR_REGEX = Regex(
    pattern = "\\bloading\\s*=\\s*([\"'])lazy\\1",
    options = setOf(RegexOption.IGNORE_CASE)
)

/** A document as the server shows it in the browser, or with simple formatting if it did not render it. */
@Composable
fun MarkdownView(
    document: Document,
    client: ForgejoApiClient,
    repoHtmlUrl: String,
    owner: String,
    repoName: String,
    branch: String,
    modifier: Modifier = Modifier
) {
    if (document.html == null) {
        PlainMarkdown(document.text, modifier)
    } else {
        RichHtmlMarkdownWebView(document.html, client, repoHtmlUrl, owner, repoName, branch, document.path.substringBeforeLast('/', ""), modifier)
    }
}

private class PageBridge(private val onHeight: (Int) -> Unit, private val onAnchor: (Int) -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onContentHeight(heightCssPx: Int) {
        if (heightCssPx > 0) main.post { onHeight(heightCssPx) }
    }

    /** The page is as high as its text, so the list around it has to scroll. */
    @JavascriptInterface
    fun onAnchor(topCssPx: Int) {
        main.post { onAnchor.invoke(topCssPx) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun RichHtmlMarkdownWebView(
    bodyHtml: String,
    client: ForgejoApiClient,
    repoHtmlUrl: String,
    owner: String,
    repoName: String,
    branch: String,
    folder: String,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.surface.luminance() < 0.5f
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val place = remember { BringIntoViewRequester() }
    val uriHandler by rememberUpdatedState(LocalUriHandler.current)

    val fullHtml = remember(bodyHtml, colorScheme, isDark) {
        buildHtmlDocument(
            bodyHtml = bodyHtml,
            textHex = colorScheme.onSurface.toHexCss(),
            mutedTextHex = colorScheme.onSurfaceVariant.toHexCss(),
            linkHex = colorScheme.primary.toHexCss(),
            surfaceVariantHex = colorScheme.surfaceVariant.toHexCss(),
            borderHex = colorScheme.outlineVariant.toHexCss(),
            isDark = isDark
        )
    }

    var heightCssPx by remember(fullHtml) { mutableIntStateOf(120) }
    val showHeight by rememberUpdatedState<(Int) -> Unit> { heightCssPx = (it + 12).coerceAtLeast(40) }
    val maxHeight = (MAX_HEIGHT_PX / density).toInt()
    val baseUrl = remember(client, owner, repoName, branch, folder) { client.baseUrl(owner, repoName, branch, folder) }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    loadsImagesAutomatically = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    useWideViewPort = false
                    loadWithOverviewMode = false
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                }

                val bridge = PageBridge(
                    onHeight = { showHeight(it) },
                    onAnchor = { top ->
                        val y = top * density
                        val half = ctx.resources.displayMetrics.heightPixels / 2f
                        scope.launch { place.bringIntoView(Rect(0f, y, 1f, y + half)) }
                    }
                )
                addJavascriptInterface(bridge, "ForgeHubBridge")

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val path = request.url.path.orEmpty()
                        if (path.startsWith(ASSET_PREFIX)) return bundled(ctx, path.removePrefix(ASSET_PREFIX))
                        val picture = client.fetchPicture(request.url.toString(), repoHtmlUrl, branch) ?: return null
                        return WebResourceResponse(
                            picture.mimeType, picture.encoding, picture.statusCode, picture.reasonPhrase,
                            mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(picture.bytes)
                        )
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url.toString()
                        if (request.url.scheme in setOf("http", "https", "mailto")) {
                            uriHandler.openUri(client.onThisServer(url, repoHtmlUrl))
                        }
                        return true
                    }
                }
            }
        },
        update = { webView ->
            val loadKey = Pair(baseUrl, fullHtml)
            if (webView.tag != loadKey) {
                webView.tag = loadKey
                webView.loadDataWithBaseURL(baseUrl, fullHtml, "text/html", "UTF-8", null)
            }
        },
        onRelease = { it.destroy() },
        modifier = modifier
            .fillMaxWidth()
            .height(heightCssPx.coerceAtMost(maxHeight).dp)
            .bringIntoViewRequester(place)
    )
    if (heightCssPx > maxHeight) {
        Text(
            text = "This text is too long for the app. Open it in the browser to read the rest.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

/** The formula display comes with the app, so that it works without the internet. */
private fun bundled(context: android.content.Context, name: String): WebResourceResponse? {
    if (".." in name) return null
    val type = when (name.substringAfterLast('.').lowercase()) {
        "css" -> "text/css"
        "js" -> "application/javascript"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        else -> "application/octet-stream"
    }
    val stream = runCatching { context.assets.open("katex/$name") }.getOrNull() ?: return null
    val encoding = if (type.startsWith("font/")) null else "UTF-8"
    return WebResourceResponse(type, encoding, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), stream)
}

private fun Color.toHexCss(): String {
    val rgb = toArgb() and 0xFFFFFF
    return String.format("#%06X", rgb)
}

internal fun buildHtmlDocument(
    bodyHtml: String,
    textHex: String,
    mutedTextHex: String,
    linkHex: String,
    surfaceVariantHex: String,
    borderHex: String,
    isDark: Boolean
): String {
    val tableStripe = if (isDark) "rgba(255,255,255,0.035)" else "rgba(0,0,0,0.025)"
    val tableHeaderBg = if (isDark) "rgba(255,255,255,0.06)" else "rgba(0,0,0,0.04)"
    val inlineCodeBg = if (isDark) "rgba(110,118,129,0.28)" else "rgba(175,184,193,0.25)"
    val codeBlockBg = if (isDark) "#0D1117" else "#F6F8FA"
    val kbdBg = if (isDark) "#21262D" else "#F6F8FA"
    val noteColor = if (isDark) "#58A6FF" else "#0969DA"
    val tipColor = if (isDark) "#3FB950" else "#1A7F37"
    val importantColor = if (isDark) "#A371F7" else "#8250DF"
    val warningColor = if (isDark) "#D29922" else "#9A6700"
    val cautionColor = if (isDark) "#F85149" else "#CF222E"

    val chromaCss = if (isDark) {
        """
        .chroma .c, .chroma .c1, .chroma .cm, .chroma .cs { color: #8B949E; font-style: italic; }
        .chroma .cp { color: #8B949E; font-weight: bold; }
        .chroma .k, .chroma .kd, .chroma .kn, .chroma .kp, .chroma .kr, .chroma .kt, .chroma .ow { color: #FF7B72; }
        .chroma .s, .chroma .s1, .chroma .s2, .chroma .sb, .chroma .sc, .chroma .sd, .chroma .se, .chroma .sh, .chroma .si, .chroma .sr, .chroma .ss { color: #A5D6FF; }
        .chroma .m, .chroma .mb, .chroma .mf, .chroma .mh, .chroma .mi, .chroma .mo, .chroma .il { color: #79C0FF; }
        .chroma .nf, .chroma .fm { color: #D2A8FF; }
        .chroma .nc, .chroma .nn, .chroma .nd { color: #FFA657; }
        .chroma .na, .chroma .nb, .chroma .nt { color: #7EE787; }
        .chroma .nv, .chroma .vi, .chroma .vc, .chroma .vg { color: #79C0FF; }
        .chroma .gd { color: #FFDCD7; background: rgba(248,81,73,0.18); }
        .chroma .gi { color: #AFF5B4; background: rgba(63,185,80,0.18); }
        """
    } else {
        """
        .chroma .c, .chroma .c1, .chroma .cm, .chroma .cs { color: #6E7781; font-style: italic; }
        .chroma .cp { color: #6E7781; font-weight: bold; }
        .chroma .k, .chroma .kd, .chroma .kn, .chroma .kp, .chroma .kr, .chroma .kt, .chroma .ow { color: #CF222E; }
        .chroma .s, .chroma .s1, .chroma .s2, .chroma .sb, .chroma .sc, .chroma .sd, .chroma .se, .chroma .sh, .chroma .si, .chroma .sr, .chroma .ss { color: #0A3069; }
        .chroma .m, .chroma .mb, .chroma .mf, .chroma .mh, .chroma .mi, .chroma .mo, .chroma .il { color: #0550AE; }
        .chroma .nf, .chroma .fm { color: #8250DF; }
        .chroma .nc, .chroma .nn, .chroma .nd { color: #953800; }
        .chroma .na, .chroma .nb, .chroma .nt { color: #116329; }
        .chroma .nv, .chroma .vi, .chroma .vc, .chroma .vg { color: #0550AE; }
        .chroma .gd { color: #82071E; background: #FFEBE9; }
        .chroma .gi { color: #116329; background: #DAFBE1; }
        """
    }

    val eagerBodyHtml = LAZY_LOADING_ATTR_REGEX.replace(bodyHtml, "loading=\"eager\"")

    return """<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0">
<link rel="stylesheet" href="${ASSET_PREFIX}katex.min.css">
<style>
  :root {
    --text: $textHex;
    --muted: $mutedTextHex;
    --link: $linkHex;
    --surface-var: $surfaceVariantHex;
    --border: $borderHex;
    --code-bg: $codeBlockBg;
    --inline-code-bg: $inlineCodeBg;
  }
  * { box-sizing: border-box; }
  html, body {
    margin: 0;
    padding: 0;
    height: auto !important;
    min-height: 0 !important;
    background: transparent;
    color: var(--text);
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
    font-size: 14.5px;
    line-height: 1.6;
    word-wrap: break-word;
    overflow-wrap: anywhere;
    -webkit-text-size-adjust: 100%;
  }
  body > :first-child { margin-top: 0 !important; }
  body > :last-child { margin-bottom: 0 !important; }

  h1, h2, h3, h4, h5, h6 {
    margin-top: 20px;
    margin-bottom: 10px;
    font-weight: 700;
    line-height: 1.3;
    color: var(--text);
  }
  h1 { font-size: 1.55em; padding-bottom: 0.3em; border-bottom: 1px solid var(--border); }
  h2 { font-size: 1.3em; padding-bottom: 0.25em; border-bottom: 1px solid var(--border); }
  h3 { font-size: 1.12em; }
  h4 { font-size: 1.0em; }
  h5 { font-size: 0.92em; }
  h6 { font-size: 0.88em; color: var(--muted); }
  h1 img, h2 img, h3 img, h4 img {
    vertical-align: middle;
    display: inline-block;
    margin-right: 4px;
  }

  p { margin-top: 0; margin-bottom: 12px; }
  a { color: var(--link); text-decoration: none; }
  a:active { text-decoration: underline; }
  hr {
    height: 1px;
    border: 0;
    background: var(--border);
    margin: 18px 0;
  }
  strong, b { font-weight: 600; }
  del { color: var(--muted); }

  img, svg {
    max-width: 100%;
    height: auto;
  }
  img {
    border-radius: 6px;
    vertical-align: middle;
  }
  p > a > img {
    margin: 2px 2px 2px 0;
  }

  ul, ol {
    margin-top: 0;
    margin-bottom: 12px;
    padding-left: 22px;
  }
  li { margin-bottom: 4px; }
  li > p { margin-bottom: 6px; }
  li.task-list-item {
    list-style-type: none;
    margin-left: -18px;
  }
  li.task-list-item input[type="checkbox"] {
    margin-right: 8px;
    vertical-align: middle;
    accent-color: var(--link);
  }

  code {
    font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Roboto Mono", monospace;
    font-size: 0.88em;
    background: var(--inline-code-bg);
    padding: 0.15em 0.4em;
    border-radius: 5px;
  }
  pre {
    background: var(--code-bg);
    border: 1px solid var(--border);
    border-radius: 8px;
    padding: 12px;
    margin: 12px 0;
    overflow-x: auto;
    -webkit-overflow-scrolling: touch;
    line-height: 1.45;
  }
  pre code {
    background: transparent;
    padding: 0;
    border-radius: 0;
    font-size: 12.5px;
    white-space: pre;
    word-wrap: normal;
    overflow-wrap: normal;
  }

  .table-wrap {
    width: 100%;
    overflow-x: auto;
    -webkit-overflow-scrolling: touch;
    margin: 12px 0;
    border-radius: 8px;
  }
  table {
    border-collapse: collapse;
    width: max-content;
    min-width: 100%;
    font-size: 13.5px;
  }
  th, td {
    border: 1px solid var(--border);
    padding: 7px 11px;
    text-align: left;
    word-wrap: normal;
    overflow-wrap: break-word;
  }
  th {
    font-weight: 600;
    background: $tableHeaderBg;
  }
  tr:nth-child(2n) td {
    background: $tableStripe;
  }
  th[align="center"], td[align="center"] { text-align: center; }
  th[align="right"], td[align="right"] { text-align: right; }

  blockquote {
    margin: 12px 0;
    padding: 4px 12px;
    color: var(--muted);
    border-left: 3px solid var(--border);
  }
  blockquote > :last-child { margin-bottom: 0; }

  blockquote.attention-header {
    padding: 8px 12px;
    border-radius: 0 6px 6px 0;
    color: var(--text);
  }
  blockquote.attention-header .attention-title {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-bottom: 6px;
    font-weight: 600;
  }
  blockquote.attention-header .attention-title svg {
    fill: currentColor;
    flex-shrink: 0;
  }
  blockquote.attention-note { border-left-color: $noteColor; background: ${noteColor}14; }
  blockquote.attention-note .attention-title, strong.attention-note { color: $noteColor; }
  blockquote.attention-tip { border-left-color: $tipColor; background: ${tipColor}14; }
  blockquote.attention-tip .attention-title, strong.attention-tip { color: $tipColor; }
  blockquote.attention-important { border-left-color: $importantColor; background: ${importantColor}14; }
  blockquote.attention-important .attention-title, strong.attention-important { color: $importantColor; }
  blockquote.attention-warning { border-left-color: $warningColor; background: ${warningColor}14; }
  blockquote.attention-warning .attention-title, strong.attention-warning { color: $warningColor; }
  blockquote.attention-caution { border-left-color: $cautionColor; background: ${cautionColor}14; }
  blockquote.attention-caution .attention-title, strong.attention-caution { color: $cautionColor; }

  details {
    border: 1px solid var(--border);
    border-radius: 8px;
    padding: 8px 12px;
    margin: 10px 0;
  }
  summary {
    cursor: pointer;
    font-weight: 600;
    outline: none;
  }
  details[open] > summary {
    margin-bottom: 8px;
  }

  kbd {
    display: inline-block;
    padding: 2px 6px;
    font-size: 11.5px;
    line-height: 1.2;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    color: var(--text);
    background: $kbdBg;
    border: 1px solid var(--border);
    border-radius: 5px;
    box-shadow: inset 0 -1px 0 var(--border);
  }

  .math-block {
    overflow-x: auto;
    overflow-y: hidden;
    -webkit-overflow-scrolling: touch;
    padding: 6px 2px;
    margin: 10px 0;
    text-align: center;
  }
  .math-block .katex-display {
    margin: 0;
  }
  .math-inline {
    display: inline;
  }
  .katex {
    font-size: 1.05em;
  }
  .katex, .katex * {
    overflow-wrap: normal;
    word-wrap: normal;
  }
  .katex svg {
    height: inherit;
  }
  $chromaCss
</style>
</head>
<body>
$eagerBodyHtml
<script src="${ASSET_PREFIX}katex.min.js"></script>
<script src="${ASSET_PREFIX}mhchem.min.js"></script>
<script>
(function() {
  function wrapTables() {
    var tables = document.querySelectorAll('table');
    for (var i = 0; i < tables.length; i++) {
      var tbl = tables[i];
      if (tbl.parentElement && tbl.parentElement.classList.contains('table-wrap')) continue;
      var wrap = document.createElement('div');
      wrap.className = 'table-wrap';
      tbl.parentNode.insertBefore(wrap, tbl);
      wrap.appendChild(tbl);
    }
  }

  function renderTexToNode(tex, isDisplay) {
    var container = document.createElement(isDisplay ? 'div' : 'span');
    container.className = isDisplay ? 'math-block' : 'math-inline';
    try {
      katex.render(tex, container, {
        displayMode: isDisplay,
        throwOnError: false,
        strict: false,
        trust: false
      });
    } catch (e) {
      container.textContent = tex;
    }
    return container;
  }

  var SKIP_TAGS = {
    CODE: 1, PRE: 1, SCRIPT: 1, STYLE: 1, TEXTAREA: 1,
    KBD: 1, SAMP: 1, SVG: 1, NOSCRIPT: 1
  };

  function isEscaped(str, idx) {
    var bs = 0;
    for (var k = idx - 1; k >= 0 && str.charAt(k) === '\\'; k--) bs++;
    return (bs % 2) === 1;
  }

  function findNextDelimiter(text, from) {
    var best = null;
    var patterns = [
      { open: '$$', close: '$$', display: true },
      { open: '\\[', close: '\\]', display: true },
      { open: '\\(', close: '\\)', display: false },
      { open: '$', close: '$', display: false }
    ];
    for (var p = 0; p < patterns.length; p++) {
      var pat = patterns[p];
      var idx = from;
      while (idx < text.length) {
        var pos = text.indexOf(pat.open, idx);
        if (pos === -1) break;
        if (isEscaped(text, pos)) {
          idx = pos + 1;
          continue;
        }
        // Avoid matching single '$' when it's actually '$$'
        if (pat.open === '$' && text.charAt(pos + 1) === '$') {
          idx = pos + 2;
          continue;
        }
        if (best === null || pos < best.pos || (pos === best.pos && pat.open.length > best.pat.open.length)) {
          best = { pos: pos, pat: pat };
        }
        break;
      }
    }
    return best;
  }

  function looksLikeCurrency(expr, charAfterClose) {
    // Closing '$' immediately followed by a digit (e.g. "$5/sq ft up to $1,500") is currency
    if (charAfterClose && charAfterClose >= '0' && charAfterClose <= '9') return true;
    // Pure money-like text starting with digits and containing English words without LaTeX commands
    if (/^\d[\d,.]*\s+[A-Za-z]/.test(expr) && !/[\\^_{}=<>]/.test(expr)) return true;
    return false;
  }

  function splitTextWithMath(text) {
    var parts = [];
    var cursor = 0;
    var foundAny = false;

    while (cursor < text.length) {
      var hit = findNextDelimiter(text, cursor);
      if (!hit) {
        if (cursor < text.length) parts.push({ type: 'text', value: text.slice(cursor) });
        break;
      }
      var openPos = hit.pos;
      var pat = hit.pat;
      var contentStart = openPos + pat.open.length;

      // For single '$', opening '$' cannot be followed by whitespace
      if (pat.open === '$' && (contentStart >= text.length || /\s/.test(text.charAt(contentStart)))) {
        parts.push({ type: 'text', value: text.slice(cursor, contentStart) });
        cursor = contentStart;
        continue;
      }

      // Search for matching close delimiter
      var searchFrom = contentStart;
      var closePos = -1;
      while (searchFrom < text.length) {
        var c = text.indexOf(pat.close, searchFrom);
        if (c === -1) break;
        if (isEscaped(text, c)) {
          searchFrom = c + 1;
          continue;
        }
        if (pat.open === '$') {
          if (c > contentStart && /\s/.test(text.charAt(c - 1))) {
            searchFrom = c + 1;
            continue;
          }
          if (text.charAt(c + 1) === '$') {
            searchFrom = c + 2;
            continue;
          }
        }
        closePos = c;
        break;
      }

      if (closePos === -1 || closePos === contentStart) {
        parts.push({ type: 'text', value: text.slice(cursor, contentStart) });
        cursor = contentStart;
        continue;
      }

      var expr = text.slice(contentStart, closePos);
      var afterClose = text.charAt(closePos + pat.close.length);
      if (pat.open === '$' && (expr.indexOf('\n') !== -1 || looksLikeCurrency(expr, afterClose))) {
        parts.push({ type: 'text', value: text.slice(cursor, contentStart) });
        cursor = contentStart;
        continue;
      }

      if (openPos > cursor) {
        parts.push({ type: 'text', value: text.slice(cursor, openPos) });
      }
      parts.push({ type: 'math', value: expr.trim(), display: pat.display });
      foundAny = true;
      cursor = closePos + pat.close.length;
    }

    return foundAny ? parts : null;
  }

  function renderTextNodeMath(root) {
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
      acceptNode: function(node) {
        if (!node.nodeValue || (node.nodeValue.indexOf('$') === -1 && node.nodeValue.indexOf('\\(') === -1 && node.nodeValue.indexOf('\\[') === -1)) {
          return NodeFilter.FILTER_REJECT;
        }
        var p = node.parentElement;
        while (p && p !== root) {
          if (SKIP_TAGS[p.tagName]) return NodeFilter.FILTER_REJECT;
          if (p.classList && (p.classList.contains('katex') || p.classList.contains('math-block') || p.classList.contains('math-inline'))) {
            return NodeFilter.FILTER_REJECT;
          }
          p = p.parentElement;
        }
        return NodeFilter.FILTER_ACCEPT;
      }
    });

    var textNodes = [];
    var current;
    while ((current = walker.nextNode())) {
      textNodes.push(current);
    }

    for (var i = 0; i < textNodes.length; i++) {
      var tn = textNodes[i];
      var parts = splitTextWithMath(tn.nodeValue);
      if (!parts) continue;
      var frag = document.createDocumentFragment();
      for (var j = 0; j < parts.length; j++) {
        var part = parts[j];
        if (part.type === 'text') {
          frag.appendChild(document.createTextNode(part.value));
        } else if (part.value) {
          frag.appendChild(renderTexToNode(part.value, part.display));
        }
      }
      if (tn.parentNode) {
        tn.parentNode.replaceChild(frag, tn);
      }
    }
  }

  function renderMath() {
    if (typeof katex === 'undefined') return;
    var nodes = document.querySelectorAll('code.language-math, code.language-katex');
    for (var i = 0; i < nodes.length; i++) {
      var codeEl = nodes[i];
      var tex = (codeEl.textContent || '').trim();
      if (!tex) {
        codeEl.remove();
        continue;
      }
      var parentPre = codeEl.parentElement && codeEl.parentElement.tagName === 'PRE' ? codeEl.parentElement : null;
      var isDisplay = codeEl.classList.contains('display') || parentPre !== null;
      var container = renderTexToNode(tex, isDisplay);
      if (parentPre) {
        parentPre.replaceWith(container);
      } else {
        codeEl.replaceWith(container);
      }
    }
    // Render any inline/display LaTeX left unparsed by Forgejo (e.g. hyphenated math)
    renderTextNodeMath(document.body);
  }

  function reportHeight() {
    if (!window.ForgeHubBridge) return;
    var h = Math.ceil(document.body.scrollHeight || 0);
    if (h > 0) {
      window.ForgeHubBridge.onContentHeight(h);
    }
  }

  document.addEventListener('click', function(e) {
    var link = e.target.closest ? e.target.closest('a[href^="#"]') : null;
    if (!link) return;
    e.preventDefault();
    var name = link.getAttribute('href').slice(1);
    try { name = decodeURIComponent(name); } catch (_) {}
    var target = document.getElementById('user-content-' + name) || document.getElementById(name) || document.getElementsByName(name)[0];
    if (target && window.ForgeHubBridge) {
      window.ForgeHubBridge.onAnchor(Math.round(target.getBoundingClientRect().top + window.scrollY));
    }
  });

  wrapTables();
  renderMath();
  reportHeight();

  var imgs = document.querySelectorAll('img');
  for (var i = 0; i < imgs.length; i++) {
    imgs[i].loading = 'eager';
    imgs[i].addEventListener('load', reportHeight);
    imgs[i].addEventListener('error', reportHeight);
  }

  var details = document.querySelectorAll('details');
  for (var j = 0; j < details.length; j++) {
    details[j].addEventListener('toggle', function() { setTimeout(reportHeight, 20); });
  }

  if (typeof ResizeObserver !== 'undefined') {
    new ResizeObserver(reportHeight).observe(document.body);
  }
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(reportHeight);
  }
  window.addEventListener('load', reportHeight);
  setTimeout(reportHeight, 120);
  setTimeout(reportHeight, 450);
})();
</script>
</body>
</html>"""
}

/** Headings, lists, code, quotes and links, without the help of the server. */
@Composable
fun PlainMarkdown(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val lines = markdown.lines()
    var inCodeBlock = false
    var codeBlockLanguage = ""
    val codeBlockLines = mutableListOf<String>()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        var i = 0
        while (i < lines.size) {
            val line = lines[i]

            if (line.trimStart().startsWith("```")) {
                if (inCodeBlock) {
                    CodeBlock(
                        code = codeBlockLines.joinToString("\n"),
                        language = codeBlockLanguage
                    )
                    codeBlockLines.clear()
                    inCodeBlock = false
                } else {
                    inCodeBlock = true
                    codeBlockLanguage = line.trimStart().removePrefix("```").trim()
                }
                i++
                continue
            }

            if (inCodeBlock) {
                codeBlockLines.add(line)
                i++
                continue
            }

            when {
                line.startsWith("# ") -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = parseInlineFormatting(line.removePrefix("# ")),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        thickness = 1.dp
                    )
                }
                line.startsWith("## ") -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = parseInlineFormatting(line.removePrefix("## ")),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                        thickness = 1.dp
                    )
                }
                line.startsWith("### ") -> {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = parseInlineFormatting(line.removePrefix("### ")),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                line.startsWith("#### ") -> {
                    Text(
                        text = parseInlineFormatting(line.removePrefix("#### ")),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                line.startsWith("> ") -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = parseInlineFormatting(line.removePrefix("> ")),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
                line.startsWith("---") || line.startsWith("***") -> {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                    val indent = line.takeWhile { it.isWhitespace() }.length
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (indent * 6 + 4).coerceAtMost(48).dp)
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = parseInlineFormatting(line.trimStart().substring(2)),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    }
                }
                line.isBlank() -> {
                    Spacer(modifier = Modifier.height(2.dp))
                }
                else -> {
                    Text(
                        text = parseInlineFormatting(line),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            lineHeight = 22.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }

            i++
        }

        if (inCodeBlock && codeBlockLines.isNotEmpty()) {
            CodeBlock(
                code = codeBlockLines.joinToString("\n"),
                language = codeBlockLanguage
            )
        }
    }
}

@Composable
fun CodeBlock(
    code: String,
    language: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp)),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = CardDefaults.outlinedCardBorder()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            if (language.isNotBlank()) {
                Text(
                    text = language.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp
                    ),
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
            Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Text(
                    text = code,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private val INLINE = Regex(
    "`([^`]+)`" + // 1 code
        "|!\\[([^\\]]*)\\]\\([^)]*\\)" + // 2 text of a picture
        "|\\[([^\\]]+)\\]\\(([^)\\s]+)[^)]*\\)" + // 3 and 4 link
        "|\\*\\*(?!\\s)(.+?)(?<!\\s)\\*\\*" + // 5 bold
        "|\\*(?![\\s*])([^*]+?)(?<!\\s)\\*" // 6 italic
)

fun parseInlineFormatting(text: String): AnnotatedString = buildAnnotatedString {
    var end = 0
    for (match in INLINE.findAll(text)) {
        append(text.substring(end, match.range.first))
        end = match.range.last + 1
        val (code, picture, linkText, link, bold, italic) = match.destructured
        when {
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)) { append(code) }
            link.startsWith("https://") || link.startsWith("http://") -> withLink(LinkAnnotation.Url(link, LINK_STYLE)) { append(linkText) }
            link.isNotEmpty() -> append(linkText) // to another file, which has no address here
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            else -> append(picture)
        }
    }
    append(text.substring(end))
}

private val LINK_STYLE = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
