package com.naryzach.forgehub.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.naryzach.forgehub.data.api.ForgejoApiClient
import java.io.ByteArrayInputStream
import java.net.URLEncoder

private const val ASSET_PREFIX = "/__forgehub_assets__/katex/"
private val FORGEJO_MEDIA_PATH_REGEX = Regex(
    "^/([^/]+)/([^/]+)/(?:media|raw)/(?:branch|tag|commit)/([^/]+)/(.+)$"
)

@Composable
fun MarkdownView(
    markdown: String,
    modifier: Modifier = Modifier,
    apiClient: ForgejoApiClient? = null,
    serverBaseUrl: String = "",
    owner: String = "",
    repoName: String = "",
    branch: String = "main",
    directoryPath: String = "",
    fileName: String = "README.md"
) {
    if (apiClient != null && serverBaseUrl.isNotBlank() && owner.isNotBlank() && repoName.isNotBlank()) {
        var renderedHtml by remember(markdown, serverBaseUrl, owner, repoName, branch, directoryPath, fileName) {
            mutableStateOf<String?>(null)
        }
        var renderFailed by remember(markdown, serverBaseUrl, owner, repoName, branch, directoryPath, fileName) {
            mutableStateOf(false)
        }

        LaunchedEffect(markdown, serverBaseUrl, owner, repoName, branch, directoryPath, fileName) {
            renderFailed = false
            renderedHtml = null
            apiClient.renderMarkup(
                markdown = markdown,
                owner = owner,
                repo = repoName,
                ref = branch,
                directoryPath = directoryPath,
                fileName = fileName
            ).onSuccess { html ->
                renderedHtml = html
            }.onFailure {
                renderFailed = true
            }
        }

        when {
            renderedHtml != null -> {
                RichHtmlMarkdownWebView(
                    bodyHtml = renderedHtml ?: "",
                    apiClient = apiClient,
                    serverBaseUrl = serverBaseUrl,
                    owner = owner,
                    repoName = repoName,
                    branch = branch,
                    modifier = modifier
                )
            }
            renderFailed -> {
                PlainMarkdownFallback(markdown = markdown, modifier = modifier)
            }
            else -> {
                Box(
                    modifier = modifier
                        .fillMaxWidth()
                        .height(80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        }
    } else {
        PlainMarkdownFallback(markdown = markdown, modifier = modifier)
    }
}

private class MarkdownHeightBridge(
    private val mainHandler: Handler,
    private val onHeightChanged: (Int) -> Unit
) {
    @JavascriptInterface
    @Suppress("unused")
    fun onContentHeight(heightCssPx: Int) {
        if (heightCssPx > 0) {
            mainHandler.post { onHeightChanged(heightCssPx) }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun RichHtmlMarkdownWebView(
    bodyHtml: String,
    apiClient: ForgejoApiClient,
    serverBaseUrl: String,
    owner: String,
    repoName: String,
    branch: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.surface.luminance() < 0.5f
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val cleanServerBase = remember(serverBaseUrl) { serverBaseUrl.trim().trimEnd('/') }
    val serverUri = remember(cleanServerBase) { runCatching { Uri.parse(cleanServerBase) }.getOrNull() }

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

    var contentHeightDp by remember(fullHtml) { mutableStateOf(120.dp) }
    val latestOnHeight = rememberUpdatedState<(Int) -> Unit> { px ->
        val next = (px + 12).coerceAtLeast(40).dp
        if (next != contentHeightDp) {
            contentHeightDp = next
        }
    }

    val bridge = remember {
        MarkdownHeightBridge(mainHandler) { px -> latestOnHeight.value(px) }
    }

    val currentClient = rememberUpdatedState(apiClient)
    val currentServerBase = rememberUpdatedState(cleanServerBase)
    val currentServerUri = rememberUpdatedState(serverUri)
    val currentOwner = rememberUpdatedState(owner)
    val currentRepo = rememberUpdatedState(repoName)
    val currentBranch = rememberUpdatedState(branch)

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
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    useWideViewPort = false
                    loadWithOverviewMode = false
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                }

                addJavascriptInterface(bridge, "ForgeHubBridge")

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val reqUri = request?.url ?: return null
                        val path = reqUri.path ?: ""

                        // 1. Serve bundled offline KaTeX JS / CSS / woff2 fonts from APK assets
                        if (path.startsWith(ASSET_PREFIX)) {
                            val rel = path.removePrefix(ASSET_PREFIX)
                            if (rel.contains("..")) return null
                            return runCatching {
                                val stream = ctx.assets.open("katex/$rel")
                                val mime = when {
                                    rel.endsWith(".css", ignoreCase = true) -> "text/css"
                                    rel.endsWith(".js", ignoreCase = true) -> "application/javascript"
                                    rel.endsWith(".woff2", ignoreCase = true) -> "font/woff2"
                                    rel.endsWith(".woff", ignoreCase = true) -> "font/woff"
                                    rel.endsWith(".ttf", ignoreCase = true) -> "font/ttf"
                                    else -> "application/octet-stream"
                                }
                                WebResourceResponse(
                                    mime,
                                    "UTF-8",
                                    200,
                                    "OK",
                                    mapOf("Access-Control-Allow-Origin" to "*"),
                                    stream
                                )
                            }.getOrNull()
                        }

                        // 2. Authenticate requests targeting the active Forgejo server (e.g. private repo images)
                        val srvUri = currentServerUri.value
                        val sameHost = srvUri != null &&
                            reqUri.host.equals(srvUri.host, ignoreCase = true) &&
                            effectivePort(reqUri) == effectivePort(srvUri)

                        if (sameHost) {
                            val resolvedApiUrl = resolveAuthenticatedForgejoUrl(
                                reqUri = reqUri,
                                serverBase = currentServerBase.value,
                                currentOwner = currentOwner.value,
                                currentRepo = currentRepo.value,
                                currentBranch = currentBranch.value
                            )
                            val resource = currentClient.value.fetchAuthenticatedResourceSync(resolvedApiUrl)
                                ?: return null

                            val mime = if (
                                path.endsWith(".svg", ignoreCase = true) &&
                                !resource.mimeType.contains("svg", ignoreCase = true)
                            ) {
                                "image/svg+xml"
                            } else {
                                resource.mimeType
                            }

                            return WebResourceResponse(
                                mime,
                                resource.encoding,
                                resource.statusCode,
                                resource.reasonPhrase,
                                mapOf("Access-Control-Allow-Origin" to "*"),
                                ByteArrayInputStream(resource.bytes)
                            )
                        }

                        return null
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val url = request?.url?.toString() ?: return false
                        if (url.startsWith("#")) return false
                        if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                            return true
                        }
                        return true
                    }
                }
            }
        },
        update = { webView ->
            if (webView.tag != fullHtml) {
                webView.tag = fullHtml
                val base = if (cleanServerBase.isNotEmpty()) "$cleanServerBase/" else "https://forgehub.local/"
                webView.loadDataWithBaseURL(base, fullHtml, "text/html", "UTF-8", null)
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .height(contentHeightDp)
    )
}

/**
 * Translates Forgejo web media/raw URLs (which require browser cookies for private repos)
 * to the token-authenticated REST API `/api/v1/repos/{owner}/{repo}/media/{path}?ref={ref}`.
 */
private fun resolveAuthenticatedForgejoUrl(
    reqUri: Uri,
    serverBase: String,
    currentOwner: String,
    currentRepo: String,
    currentBranch: String
): String {
    val encodedPath = reqUri.encodedPath ?: return reqUri.toString()

    // Exact match for current repo + branch (handles branch names containing '/')
    val mediaPrefix = "/$currentOwner/$currentRepo/media/branch/$currentBranch/"
    val rawPrefix = "/$currentOwner/$currentRepo/raw/branch/$currentBranch/"
    val matchedCurrentPrefix = when {
        encodedPath.startsWith(mediaPrefix) -> mediaPrefix
        encodedPath.startsWith(rawPrefix) -> rawPrefix
        else -> null
    }
    if (matchedCurrentPrefix != null) {
        val filePath = encodedPath.removePrefix(matchedCurrentPrefix)
        val encodedRef = URLEncoder.encode(currentBranch, "UTF-8")
        return "$serverBase/api/v1/repos/$currentOwner/$currentRepo/media/$filePath?ref=$encodedRef"
    }

    // General match for other repos / tags / commits on the same Forgejo server
    val m = FORGEJO_MEDIA_PATH_REGEX.matchEntire(encodedPath)
    if (m != null) {
        val owner = m.groupValues[1]
        val repo = m.groupValues[2]
        val ref = m.groupValues[3]
        val filePath = m.groupValues[4]
        return "$serverBase/api/v1/repos/$owner/$repo/media/$filePath?ref=$ref"
    }

    return reqUri.toString()
}

private fun effectivePort(uri: Uri): Int {
    if (uri.port != -1) return uri.port
    return when (uri.scheme?.lowercase()) {
        "https" -> 443
        "http" -> 80
        else -> -1
    }
}

private fun Color.toHexCss(): String {
    val rgb = toArgb() and 0xFFFFFF
    return String.format("#%06X", rgb)
}

private fun buildHtmlDocument(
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
  $chromaCss
</style>
</head>
<body>
$bodyHtml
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
      if (parentPre) {
        parentPre.replaceWith(container);
      } else {
        codeEl.replaceWith(container);
      }
    }
  }

  function reportHeight() {
    if (!window.ForgeHubBridge) return;
    var h = Math.ceil(document.body.scrollHeight || 0);
    if (h > 0) {
      window.ForgeHubBridge.onContentHeight(h);
    }
  }

  wrapTables();
  renderMath();
  reportHeight();

  var imgs = document.querySelectorAll('img');
  for (var i = 0; i < imgs.length; i++) {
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

@Composable
private fun PlainMarkdownFallback(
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
                            .padding(vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(22.dp)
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
                            .padding(start = (indent * 6 + 4).dp)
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

fun parseInlineFormatting(text: String): AnnotatedString {
    return buildAnnotatedString {
        var cursor = 0
        while (cursor < text.length) {
            when {
                text[cursor] == '`' -> {
                    val end = text.indexOf('`', cursor + 1)
                    if (end != -1) {
                        pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold))
                        append(text.substring(cursor + 1, end))
                        pop()
                        cursor = end + 1
                    } else {
                        append('`')
                        cursor++
                    }
                }
                text.startsWith("**", cursor) -> {
                    val end = text.indexOf("**", cursor + 2)
                    if (end != -1) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(text.substring(cursor + 2, end))
                        pop()
                        cursor = end + 2
                    } else {
                        append("**")
                        cursor += 2
                    }
                }
                text[cursor] == '*' -> {
                    val end = text.indexOf('*', cursor + 1)
                    if (end != -1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(text.substring(cursor + 1, end))
                        pop()
                        cursor = end + 1
                    } else {
                        append('*')
                        cursor++
                    }
                }
                else -> {
                    append(text[cursor])
                    cursor++
                }
            }
        }
    }
}
