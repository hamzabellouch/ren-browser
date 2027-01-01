package com.tkno.ren.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
    data class BulletPoint(val text: String) : MarkdownBlock()
    data class BlockQuote(val text: String) : MarkdownBlock()
    data class CodeBlock(val code: String) : MarkdownBlock()
    object Divider : MarkdownBlock()
}

fun parseMarkdown(markdown: String): List<MarkdownBlock> {
    val cleanMarkdown = markdown
        .replace(Regex("</?br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</?p[^>]*>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</?div[^>]*>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</?h[1-6][^>]*>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<li[^>]*>", RegexOption.IGNORE_CASE), "- ")
        .replace(Regex("</li>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]*>"), "")

    val lines = cleanMarkdown.lines()
    val blocks = mutableListOf<MarkdownBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i].trimEnd()
        when {
            line.isBlank() -> i++
            line.startsWith("```") -> {
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                i++
                blocks.add(MarkdownBlock.CodeBlock(codeLines.joinToString("\n")))
            }
            line.startsWith("### ") -> {
                blocks.add(MarkdownBlock.Heading(3, line.removePrefix("### ").trim()))
                i++
            }
            line.startsWith("## ") -> {
                blocks.add(MarkdownBlock.Heading(2, line.removePrefix("## ").trim()))
                i++
            }
            line.startsWith("# ") -> {
                blocks.add(MarkdownBlock.Heading(1, line.removePrefix("# ").trim()))
                i++
            }
            line.trim() == "---" || line.trim() == "***" || line.trim() == "___" -> {
                blocks.add(MarkdownBlock.Divider)
                i++
            }
            line.trimStart().startsWith("> ") || line.trim() == ">" -> {
                val quoteText = line.trimStart().removePrefix(">").trim()
                blocks.add(MarkdownBlock.BlockQuote(quoteText))
                i++
            }
            line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") || line.trimStart().startsWith("+ ") -> {
                val bulletText = line.trimStart().substring(2).trim()
                blocks.add(MarkdownBlock.BulletPoint(bulletText))
                i++
            }
            else -> {
                val pLines = mutableListOf(line.trim())
                i++
                while (i < lines.size) {
                    val nextLine = lines[i].trim()
                    if (
                        nextLine.isBlank() ||
                            nextLine.startsWith("#") ||
                            nextLine.startsWith("```") ||
                            nextLine.startsWith("> ") ||
                            nextLine.startsWith("- ") ||
                            nextLine.startsWith("* ") ||
                            nextLine == "---"
                    ) {
                        break
                    }
                    pLines.add(nextLine)
                    i++
                }
                blocks.add(MarkdownBlock.Paragraph(pLines.joinToString(" ")))
            }
        }
    }
    return blocks
}

@Composable
fun parseInlineStyles(
    text: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    codeBgColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
): AnnotatedString {
    val cleanText = text.replace(Regex("<[^>]*>"), "")
    return buildAnnotatedString {
        var i = 0
        while (i < cleanText.length) {
            if (cleanText.startsWith("**", i)) {
                val endIndex = cleanText.indexOf("**", i + 2)
                if (endIndex != -1) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(cleanText.substring(i + 2, endIndex))
                    pop()
                    i = endIndex + 2
                    continue
                }
            } else if (cleanText.startsWith("__", i)) {
                val endIndex = cleanText.indexOf("__", i + 2)
                if (endIndex != -1) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(cleanText.substring(i + 2, endIndex))
                    pop()
                    i = endIndex + 2
                    continue
                }
            } else if (cleanText[i] == '`') {
                val endIndex = cleanText.indexOf('`', i + 1)
                if (endIndex != -1) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBgColor,
                            fontSize = 13.sp,
                        )
                    )
                    append(" ${cleanText.substring(i + 1, endIndex)} ")
                    pop()
                    i = endIndex + 1
                    continue
                }
            } else if (cleanText[i] == '[') {
                val closeBracket = cleanText.indexOf(']', i + 1)
                if (closeBracket != -1 && closeBracket + 1 < cleanText.length && cleanText[closeBracket + 1] == '(') {
                    val closeParen = cleanText.indexOf(')', closeBracket + 2)
                    if (closeParen != -1) {
                        val linkLabel = cleanText.substring(i + 1, closeBracket)
                        pushStyle(
                            SpanStyle(
                                color = accentColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium,
                            )
                        )
                        append(linkLabel)
                        pop()
                        i = closeParen + 1
                        continue
                    }
                }
            } else if (cleanText[i] == '*') {
                val endIndex = cleanText.indexOf('*', i + 1)
                if (endIndex != -1 && !cleanText.startsWith("**", i)) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(cleanText.substring(i + 1, endIndex))
                    pop()
                    i = endIndex + 1
                    continue
                }
            }
            append(cleanText[i])
            i++
        }
    }
}

@Composable
fun MarkdownRenderer(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val blocks = parseMarkdown(markdown)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = parseInlineStyles(block.text),
                        style = style,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = parseInlineStyles(block.text),
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is MarkdownBlock.BulletPoint -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.Top,
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = parseInlineStyles(block.text),
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is MarkdownBlock.BlockQuote -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(modifier = Modifier.padding(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(20.dp)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = parseInlineStyles(block.text),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontStyle = FontStyle.Italic,
                                    lineHeight = 20.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = block.code,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                is MarkdownBlock.Divider -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
    }
}
