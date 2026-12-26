package dev.animeshvarma.aetherion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

/** Lightweight Markdown block model used by Hub README rendering (pure, unit-tested). */
sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Bullet(val text: String, val depth: Int = 0) : MarkdownBlock
    data class Numbered(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
}

object MarkdownParser {
    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val numbered = Regex("^\\s*\\d+[.)]\\s+(.*)$")
    private val quote = Regex("^\\s*>\\s?(.*)$")

    fun parse(markdown: String): List<MarkdownBlock> {
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraph = StringBuilder()
        val code = StringBuilder()
        var inCode = false

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(paragraph.toString().trim())
                paragraph.clear()
            }
        }

        for (rawLine in markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val line = rawLine.trimEnd()
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                if (inCode) {
                    blocks += MarkdownBlock.Code(code.toString().trimEnd('\n'))
                    code.clear()
                    inCode = false
                } else {
                    flushParagraph()
                    inCode = true
                }
                continue
            }
            if (inCode) {
                if (code.isNotEmpty()) code.append('\n')
                code.append(line)
                continue
            }
            if (trimmed.isEmpty()) {
                flushParagraph()
                continue
            }
            val headingMatch = heading.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                blocks += MarkdownBlock.Heading(
                    level = headingMatch.groupValues[1].length,
                    text = headingMatch.groupValues[2].trim()
                )
                continue
            }
            val bulletMatch = bullet.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                val depth = bulletMatch.groupValues[1].replace("\t", "  ").length / 2
                blocks += MarkdownBlock.Bullet(bulletMatch.groupValues[2].trim(), depth)
                continue
            }
            val numberedMatch = numbered.matchEntire(line)
            if (numberedMatch != null) {
                flushParagraph()
                blocks += MarkdownBlock.Numbered(numberedMatch.groupValues[1].trim())
                continue
            }
            val quoteMatch = quote.matchEntire(line)
            if (quoteMatch != null) {
                flushParagraph()
                blocks += MarkdownBlock.Quote(quoteMatch.groupValues[1].trim())
                continue
            }
            if (paragraph.isNotEmpty()) paragraph.append(' ')
            paragraph.append(trimmed)
        }
        if (inCode) {
            blocks += MarkdownBlock.Code(code.toString().trimEnd('\n'))
        }
        flushParagraph()
        return blocks
    }
}

private val inlineToken = Regex("(\\*\\*[^*]+\\*\\*|`[^`]+`|\\[[^\\]]+\\]\\([^)]+\\))")

@Composable
fun MarkdownContent(markdown: String, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    val uriHandler = LocalUriHandler.current
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest
    val linkColor = MaterialTheme.colorScheme.primary

    fun inline(text: String): AnnotatedString = buildAnnotatedString(text, codeBackground, linkColor)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }
                    ClickableText(
                        text = inline(block.text),
                        style = style.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        ),
                        onClick = { offset ->
                            val url = inline(block.text)
                                .getStringAnnotations("URL", offset, offset)
                                .firstOrNull()?.item
                            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                                uriHandler.openUri(url)
                            }
                        }
                    )
                }
                is MarkdownBlock.Paragraph -> {
                    val annotated = inline(block.text)
                    ClickableText(
                        text = annotated,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        onClick = { offset ->
                            val url = annotated.getStringAnnotations("URL", offset, offset)
                                .firstOrNull()?.item
                            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                                uriHandler.openUri(url)
                            }
                        }
                    )
                }
                is MarkdownBlock.Bullet -> {
                    Row(modifier = Modifier.fillMaxWidth().padding(start = (block.depth * 12).dp)) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(16.dp)
                        )
                        val annotated = inline(block.text)
                        ClickableText(
                            text = annotated,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f),
                            onClick = { offset ->
                                val url = annotated.getStringAnnotations("URL", offset, offset)
                                    .firstOrNull()?.item
                                if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                                    uriHandler.openUri(url)
                                }
                            }
                        )
                    }
                }
                is MarkdownBlock.Numbered -> {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(16.dp)
                        )
                        ClickableText(
                            text = inline(block.text),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f),
                            onClick = { offset ->
                                val url = inline(block.text).getStringAnnotations("URL", offset, offset)
                                    .firstOrNull()?.item
                                if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                                    uriHandler.openUri(url)
                                }
                            }
                        )
                    }
                }
                is MarkdownBlock.Code -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = block.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        )
                    }
                }
                is MarkdownBlock.Quote -> {
                    Text(
                        text = inline(block.text),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontStyle = FontStyle.Italic
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(10.dp)
                    )
                }
            }
        }
    }
}

private fun buildAnnotatedString(
    text: String,
    codeBackground: androidx.compose.ui.graphics.Color,
    linkColor: androidx.compose.ui.graphics.Color
): AnnotatedString {
    val builder = AnnotatedString.Builder()
    var last = 0
    for (match in inlineToken.findAll(text)) {
        if (match.range.first > last) builder.append(text.substring(last, match.range.first))
        val token = match.value
        when {
            token.startsWith("**") && token.endsWith("**") && token.length > 4 -> {
                builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                builder.append(token.substring(2, token.length - 2))
                builder.pop()
            }
            token.startsWith("`") && token.endsWith("`") && token.length > 2 -> {
                builder.pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground
                    )
                )
                builder.append(token.substring(1, token.length - 1))
                builder.pop()
            }
            token.startsWith("[") && token.contains("](") && token.endsWith(")") -> {
                val label = token.substring(1, token.indexOf("]("))
                val url = token.substring(token.indexOf("](") + 2, token.length - 1)
                val start = builder.length
                builder.pushStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                builder.append(label)
                builder.pop()
                if (url.isNotBlank()) {
                    builder.addStringAnnotation("URL", url, start, builder.length)
                }
            }
            else -> builder.append(token)
        }
        last = match.range.last + 1
    }
    if (last < text.length) builder.append(text.substring(last))
    return builder.toAnnotatedString()
}
