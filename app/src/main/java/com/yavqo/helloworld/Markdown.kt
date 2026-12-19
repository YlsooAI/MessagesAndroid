package com.yavqo.helloworld

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class MdKind { Paragraph, Heading1, Heading2, Heading3, Bullet, Numbered, Quote, Code }

private data class MdBlock(val kind: MdKind, val text: String, val marker: String = "")

private val inlinePattern = Regex(
    "(`[^`\\n]+`" +
        "|\\*\\*[^*\\n]+\\*\\*" +
        "|__[^_\\n]+__" +
        "|~~[^~\\n]+~~" +
        "|\\*[^*\\n]+\\*" +
        "|_[^_\\n]+_" +
        "|\\[[^\\]\\n]+\\]\\([^)\\s]+\\))",
)

private fun parseBlocks(markdown: String): List<MdBlock> {
    val lines = markdown.replace("\r\n", "\n").split("\n")
    val blocks = ArrayList<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") -> {
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i])
                    i++
                }
                blocks += MdBlock(MdKind.Code, code.toString().trimEnd())
                i++
            }
            trimmed.isEmpty() -> i++
            trimmed.startsWith("### ") -> {
                blocks += MdBlock(MdKind.Heading3, trimmed.removePrefix("### ").trim())
                i++
            }
            trimmed.startsWith("## ") -> {
                blocks += MdBlock(MdKind.Heading2, trimmed.removePrefix("## ").trim())
                i++
            }
            trimmed.startsWith("# ") -> {
                blocks += MdBlock(MdKind.Heading1, trimmed.removePrefix("# ").trim())
                i++
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> {
                blocks += MdBlock(MdKind.Bullet, trimmed.drop(2).trim(), "•")
                i++
            }
            Regex("^\\d+[.)]\\s+.*").matches(trimmed) -> {
                val marker = trimmed.takeWhile { it.isDigit() }
                blocks += MdBlock(MdKind.Numbered, trimmed.drop(marker.length).drop(1).trim(), "$marker.")
                i++
            }
            trimmed.startsWith("> ") -> {
                blocks += MdBlock(MdKind.Quote, trimmed.removePrefix("> ").trim())
                i++
            }
            else -> {
                val paragraph = StringBuilder(trimmed)
                i++
                while (i < lines.size) {
                    val next = lines[i].trim()
                    if (next.isEmpty() || next.startsWith("```") || next.startsWith("#") ||
                        next.startsWith("- ") || next.startsWith("* ") || next.startsWith("+ ") ||
                        next.startsWith("> ") || Regex("^\\d+[.)]\\s+.*").matches(next)
                    ) break
                    paragraph.append(' ').append(next)
                    i++
                }
                blocks += MdBlock(MdKind.Paragraph, paragraph.toString())
            }
        }
    }
    return blocks
}

private fun inlineMarkdown(
    text: String,
    color: Color,
    linkColor: Color,
    codeColor: Color,
): AnnotatedString = buildAnnotatedString {
    var index = 0
    for (match in inlinePattern.findAll(text)) {
        if (match.range.first > index) append(text.substring(index, match.range.first))
        val token = match.value
        when {
            token.startsWith("`") -> withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    color = codeColor,
                    background = color.copy(alpha = 0.08f),
                ),
            ) {
                append(token.substring(1, token.length - 1))
            }
            token.startsWith("**") || token.startsWith("__") -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold),
            ) {
                append(token.substring(2, token.length - 2))
            }
            token.startsWith("~~") -> withStyle(
                SpanStyle(textDecoration = TextDecoration.LineThrough),
            ) {
                append(token.substring(2, token.length - 2))
            }
            token.startsWith("*") || token.startsWith("_") -> withStyle(
                SpanStyle(fontStyle = FontStyle.Italic),
            ) {
                append(token.substring(1, token.length - 1))
            }
            token.startsWith("[") -> {
                val end = token.indexOf("](")
                val label = token.substring(1, end)
                val url = token.substring(end + 2, token.length - 1)
                val link = LinkAnnotation.Url(
                    url = url,
                    styles = TextLinkStyles(
                        style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    ),
                )
                withLink(link) { append(label) }
            }
            else -> append(token)
        }
        index = match.range.last + 1
    }
    if (index < text.length) append(text.substring(index))
}

@Composable
fun MarkdownText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(text) { parseBlocks(text) }
    val linkColor = colorResource(R.color.y_blue)
    val codeBackground = colorResource(R.color.y_canvas)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block.kind) {
                MdKind.Code -> Text(
                    text = block.text,
                    color = color,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(codeBackground)
                        .padding(12.dp),
                )
                MdKind.Heading1, MdKind.Heading2, MdKind.Heading3 -> {
                    val size = when (block.kind) {
                        MdKind.Heading1 -> 20.sp
                        MdKind.Heading2 -> 18.sp
                        else -> 17.sp
                    }
                    Text(
                        text = inlineMarkdown(block.text, color, linkColor, linkColor),
                        color = color,
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = size,
                        lineHeight = (size.value + 6).sp,
                    )
                }
                MdKind.Bullet, MdKind.Numbered -> Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium)) {
                            append(block.marker)
                        }
                        append("  ")
                        append(inlineMarkdown(block.text, color, linkColor, linkColor))
                    },
                    color = color,
                    fontFamily = JakartaSans,
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                )
                MdKind.Quote -> Text(
                    text = inlineMarkdown(block.text, color, linkColor, linkColor),
                    color = color.copy(alpha = 0.75f),
                    fontFamily = JakartaSans,
                    fontStyle = FontStyle.Italic,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                )
                MdKind.Paragraph -> Text(
                    text = inlineMarkdown(block.text, color, linkColor, linkColor),
                    color = color,
                    fontFamily = JakartaSans,
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                )
            }
        }
    }
}
