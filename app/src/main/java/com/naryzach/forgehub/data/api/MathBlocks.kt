package com.naryzach.forgehub.data.api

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
