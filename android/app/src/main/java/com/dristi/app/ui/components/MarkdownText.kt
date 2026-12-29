package com.dristi.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock
    data class BulletItem(val text: String) : MarkdownBlock
    data class OrderedItem(val number: Int, val text: String) : MarkdownBlock
    data class BlockQuote(val text: String) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

object MarkdownParser {
    private val headingRegex = Regex("^(#{1,4})\\s+(.*)$")
    private val bulletRegex = Regex("^\\s*[-*•]\\s+(.*)$")
    private val orderedRegex = Regex("^\\s*(\\d+)[.)]\\s+(.*)$")
    private val quoteRegex = Regex("^\\s*>\\s?(.*)$")
    private val hrRegex = Regex("^\\s*(?:---+|\\*\\*\\*+|___+)\\s*$")
    private val fenceRegex = Regex("^\\s*```\\s*([a-zA-Z0-9_+#.-]*)\\s*$")

    private const val BLOCK_CACHE_SIZE = 128
    private const val INLINE_CACHE_SIZE = 512

    private val blockCache = object : LinkedHashMap<String, List<MarkdownBlock>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MarkdownBlock>>?): Boolean =
            size > BLOCK_CACHE_SIZE
    }

    private data class InlineCacheKey(
        val text: String,
        val inlineCodeBg: ULong,
        val linkColor: ULong,
    )

    private val inlineCache = object : LinkedHashMap<InlineCacheKey, AnnotatedString>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<InlineCacheKey, AnnotatedString>?): Boolean =
            size > INLINE_CACHE_SIZE
    }

    fun parseCached(markdown: String): List<MarkdownBlock> {
        synchronized(blockCache) {
            blockCache[markdown]?.let { return it }
        }
        val parsed = parse(markdown)
        synchronized(blockCache) {
            blockCache[markdown] = parsed
        }
        return parsed
    }

    internal fun parseInlineCached(
        text: String,
        inlineCodeBackground: Color,
        linkColor: Color,
    ): AnnotatedString {
        val key = InlineCacheKey(text, inlineCodeBackground.value, linkColor.value)
        synchronized(inlineCache) {
            inlineCache[key]?.let { return it }
        }
        val parsed = parseInlineMarkdown(
            text = text,
            inlineCodeBackground = inlineCodeBackground,
            linkColor = linkColor,
        )
        synchronized(inlineCache) {
            inlineCache[key] = parsed
        }
        return parsed
    }

    fun parse(markdown: String): List<MarkdownBlock> {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]

            // Fenced code block
            val fenceMatch = fenceRegex.matchEntire(line)
            if (fenceMatch != null) {
                val lang = fenceMatch.groupValues[1].trim().ifEmpty { null }
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    codeLines += lines[i]
                    i++
                }
                if (i < lines.size) i++ // consume closing fence
                blocks += MarkdownBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n"))
                continue
            }

            if (line.isBlank()) {
                i++
                continue
            }

            if (hrRegex.matches(line)) {
                blocks += MarkdownBlock.HorizontalRule
                i++
                continue
            }

            val headingMatch = headingRegex.matchEntire(line)
            if (headingMatch != null) {
                blocks += MarkdownBlock.Heading(
                    level = headingMatch.groupValues[1].length,
                    text = headingMatch.groupValues[2].trim(),
                )
                i++
                continue
            }

            val quoteMatch = quoteRegex.matchEntire(line)
            if (quoteMatch != null) {
                val quoteLines = mutableListOf(quoteMatch.groupValues[1])
                i++
                while (i < lines.size) {
                    val nextQuote = quoteRegex.matchEntire(lines[i]) ?: break
                    quoteLines += nextQuote.groupValues[1]
                    i++
                }
                blocks += MarkdownBlock.BlockQuote(quoteLines.joinToString("\n"))
                continue
            }

            val bulletMatch = bulletRegex.matchEntire(line)
            if (bulletMatch != null) {
                blocks += MarkdownBlock.BulletItem(bulletMatch.groupValues[1])
                i++
                continue
            }

            val orderedMatch = orderedRegex.matchEntire(line)
            if (orderedMatch != null) {
                blocks += MarkdownBlock.OrderedItem(
                    number = orderedMatch.groupValues[1].toIntOrNull() ?: 1,
                    text = orderedMatch.groupValues[2],
                )
                i++
                continue
            }

            // Collect contiguous plain paragraph lines
            val paraLines = mutableListOf(line)
            i++
            while (i < lines.size) {
                val next = lines[i]
                if (next.isBlank() ||
                    fenceRegex.matches(next) ||
                    hrRegex.matches(next) ||
                    headingRegex.matches(next) ||
                    quoteRegex.matches(next) ||
                    bulletRegex.matches(next) ||
                    orderedRegex.matches(next)
                ) {
                    break
                }
                paraLines += next
                i++
            }
            blocks += MarkdownBlock.Paragraph(paraLines.joinToString("\n"))
        }

        return blocks
    }
}

@Composable
fun MarkdownText(
    markdown: String,
    color: Color,
    modifier: Modifier = Modifier,
    baseStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val blocks = remember(markdown) { MarkdownParser.parseCached(markdown) }
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerLow
    val codeBlockText = MaterialTheme.colorScheme.onSurface
    val inlineCodeBackground = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val dividerColor = MaterialTheme.colorScheme.outlineVariant
    val quoteBarColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val linkColor = MaterialTheme.colorScheme.primary

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val headingStyle = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            3 -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            else -> baseStyle.copy(fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = rememberInlineMarkdown(
                                text = block.text,
                                inlineCodeBackground = inlineCodeBackground,
                                linkColor = linkColor,
                            ),
                            style = headingStyle,
                            color = color,
                        )
                    }

                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = rememberInlineMarkdown(
                                text = block.text,
                                inlineCodeBackground = inlineCodeBackground,
                                linkColor = linkColor,
                            ),
                            style = baseStyle,
                            color = color,
                        )
                    }

                    is MarkdownBlock.BulletItem -> {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "•",
                                style = baseStyle.copy(fontWeight = FontWeight.Bold),
                                color = color,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Text(
                                text = rememberInlineMarkdown(
                                    text = block.text,
                                    inlineCodeBackground = inlineCodeBackground,
                                    linkColor = linkColor,
                                ),
                                style = baseStyle,
                                color = color,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is MarkdownBlock.OrderedItem -> {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "${block.number}.",
                                style = baseStyle.copy(fontWeight = FontWeight.Medium),
                                color = color,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Text(
                                text = rememberInlineMarkdown(
                                    text = block.text,
                                    inlineCodeBackground = inlineCodeBackground,
                                    linkColor = linkColor,
                                ),
                                style = baseStyle,
                                color = color,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is MarkdownBlock.BlockQuote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(quoteBarColor, RoundedCornerShape(2.dp)),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = rememberInlineMarkdown(
                                    text = block.text,
                                    inlineCodeBackground = inlineCodeBackground,
                                    linkColor = linkColor,
                                ),
                                style = baseStyle.copy(fontStyle = FontStyle.Italic),
                                color = color.copy(alpha = 0.88f),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is MarkdownBlock.CodeBlock -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = codeBackground,
                            contentColor = codeBlockText,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                if (!block.language.isNullOrBlank()) {
                                    Text(
                                        text = block.language,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                                Text(
                                    text = block.code,
                                    style = TextStyle(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        color = codeBlockText,
                                    ),
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                )
                            }
                        }
                    }

                    MarkdownBlock.HorizontalRule -> {
                        HorizontalDivider(
                            color = dividerColor,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberInlineMarkdown(
    text: String,
    inlineCodeBackground: Color,
    linkColor: Color,
): AnnotatedString = remember(text, inlineCodeBackground, linkColor) {
    MarkdownParser.parseInlineCached(
        text = text,
        inlineCodeBackground = inlineCodeBackground,
        linkColor = linkColor,
    )
}

internal fun parseInlineMarkdown(
    text: String,
    inlineCodeBackground: Color,
    linkColor: Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val len = text.length

    while (i < len) {
        // Inline code: `...`
        if (text[i] == '`') {
            val end = text.indexOf('`', startIndex = i + 1)
            if (end != -1) {
                val code = text.substring(i + 1, end)
                val start = length
                append(code)
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = inlineCodeBackground,
                        fontSize = 14.sp,
                    ),
                    start = start,
                    end = length,
                )
                i = end + 1
                continue
            }
        }

        // Link: [label](url)
        if (text[i] == '[') {
            val closeBracket = text.indexOf(']', startIndex = i + 1)
            if (closeBracket != -1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', startIndex = closeBracket + 2)
                if (closeParen != -1) {
                    val label = text.substring(i + 1, closeBracket)
                    val url = text.substring(closeBracket + 2, closeParen).trim()
                    if (url.startsWith("https://") || url.startsWith("http://")) {
                        val start = length
                        append(label)
                        addLink(
                            LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = linkColor,
                                        textDecoration = TextDecoration.Underline,
                                    ),
                                ),
                            ),
                            start = start,
                            end = length,
                        )
                        i = closeParen + 1
                        continue
                    }
                }
            }
        }

        // Bold + Italic: ***...***
        if (text.startsWith("***", i)) {
            val end = text.indexOf("***", startIndex = i + 3)
            if (end != -1 && end > i + 3) {
                val inner = text.substring(i + 3, end)
                val start = length
                append(parseInlineMarkdown(inner, inlineCodeBackground, linkColor))
                addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic),
                    start = start,
                    end = length,
                )
                i = end + 3
                continue
            }
        }

        // Bold: **...** or __...__
        if (text.startsWith("**", i) || text.startsWith("__", i)) {
            val marker = text.substring(i, i + 2)
            val end = text.indexOf(marker, startIndex = i + 2)
            if (end != -1 && end > i + 2) {
                val inner = text.substring(i + 2, end)
                val start = length
                append(parseInlineMarkdown(inner, inlineCodeBackground, linkColor))
                addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold),
                    start = start,
                    end = length,
                )
                i = end + 2
                continue
            }
        }

        // Strikethrough: ~~...~~
        if (text.startsWith("~~", i)) {
            val end = text.indexOf("~~", startIndex = i + 2)
            if (end != -1 && end > i + 2) {
                val inner = text.substring(i + 2, end)
                val start = length
                append(parseInlineMarkdown(inner, inlineCodeBackground, linkColor))
                addStyle(
                    SpanStyle(textDecoration = TextDecoration.LineThrough),
                    start = start,
                    end = length,
                )
                i = end + 2
                continue
            }
        }

        // Italic: *...* or _..._ (avoid splitting identifiers like foo_bar_baz)
        if (text[i] == '*' || (text[i] == '_' && (i == 0 || !text[i - 1].isLetterOrDigit()))) {
            val marker = text[i]
            val end = text.indexOf(marker, startIndex = i + 1)
            if (end != -1 &&
                end > i + 1 &&
                text[i + 1] != ' ' &&
                text[end - 1] != ' ' &&
                (marker == '*' || end + 1 >= len || !text[end + 1].isLetterOrDigit())
            ) {
                val inner = text.substring(i + 1, end)
                val start = length
                append(parseInlineMarkdown(inner, inlineCodeBackground, linkColor))
                addStyle(
                    SpanStyle(fontStyle = FontStyle.Italic),
                    start = start,
                    end = length,
                )
                i = end + 1
                continue
            }
        }

        append(text[i])
        i++
    }
}
