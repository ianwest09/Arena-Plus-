package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Code(val language: String, val code: String, val isClosed: Boolean = true) : MarkdownBlock()
    data class Table(val rows: List<List<String>>) : MarkdownBlock()
    data class BlockQuote(val text: String) : MarkdownBlock()
    data class BulletItem(val level: Int, val text: String) : MarkdownBlock()
    data class OrderedItem(val number: Int, val text: String) : MarkdownBlock()
    data class TaskItem(val checked: Boolean, val text: String) : MarkdownBlock()
    data object Divider : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
}

private val ORDERED_LIST_REGEX = Regex("^(\\d+)[.)]\\s+(.+)$")
private val TASK_LIST_REGEX = Regex("^[-*+]\\s+\\[([ xX])]\\s*(.*)$")
private val BULLET_LIST_REGEX = Regex("^(\\s*)[-*+]\\s+(.+)$")

fun parseMarkdownBlocks(raw: String): List<MarkdownBlock> {
    if (raw.isEmpty()) return emptyList()
    val lines = raw.lines()
    val result = mutableListOf<MarkdownBlock>()
    val para = mutableListOf<String>()
    val codeBuf = mutableListOf<String>()
    val tableBuf = mutableListOf<List<String>>()
    val quoteBuf = mutableListOf<String>()
    var inCode = false
    var codeLang = ""

    fun flushPara() {
        if (para.isNotEmpty()) {
            val txt = para.joinToString("\n").trim()
            if (txt.isNotEmpty()) result.add(MarkdownBlock.Paragraph(txt))
            para.clear()
        }
    }

    fun flushTable() {
        if (tableBuf.isNotEmpty()) {
            result.add(MarkdownBlock.Table(tableBuf.toList()))
            tableBuf.clear()
        }
    }

    fun flushQuote() {
        if (quoteBuf.isNotEmpty()) {
            val txt = quoteBuf.joinToString("\n").trim()
            if (txt.isNotEmpty()) result.add(MarkdownBlock.BlockQuote(txt))
            quoteBuf.clear()
        }
    }

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (inCode) {
                result.add(MarkdownBlock.Code(codeLang, codeBuf.joinToString("\n"), isClosed = true))
                codeBuf.clear()
                inCode = false
                codeLang = ""
            } else {
                flushPara()
                flushTable()
                flushQuote()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
            }
            continue
        }
        if (inCode) {
            codeBuf.add(line)
            continue
        }

        if (trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.count { it == '|' } >= 3) {
            flushPara()
            flushQuote()
            val isSeparator = trimmed.replace("|", "").replace("-", "").replace(":", "").replace(" ", "").isEmpty()
            if (!isSeparator) {
                val cells = trimmed.trim('|').split('|').map { it.trim() }
                tableBuf.add(cells)
            }
            continue
        } else {
            flushTable()
        }

        if (trimmed.startsWith(">")) {
            flushPara()
            quoteBuf.add(trimmed.removePrefix(">").trimStart())
            continue
        } else {
            flushQuote()
        }

        if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
            flushPara()
            result.add(MarkdownBlock.Divider)
            continue
        }

        if (trimmed.startsWith("#")) {
            val level = trimmed.takeWhile { it == '#' }.length
            if (level in 1..4 && (trimmed.length == level || trimmed[level].isWhitespace())) {
                flushPara()
                result.add(MarkdownBlock.Heading(level, trimmed.drop(level).trim()))
                continue
            }
        }

        val taskMatch = TASK_LIST_REGEX.matchEntire(trimmed)
        if (taskMatch != null) {
            flushPara()
            val isChecked = taskMatch.groupValues[1].equals("x", ignoreCase = true)
            result.add(MarkdownBlock.TaskItem(isChecked, taskMatch.groupValues[2]))
            continue
        }

        val orderedMatch = ORDERED_LIST_REGEX.matchEntire(trimmed)
        if (orderedMatch != null) {
            flushPara()
            val num = orderedMatch.groupValues[1].toIntOrNull() ?: 1
            result.add(MarkdownBlock.OrderedItem(num, orderedMatch.groupValues[2]))
            continue
        }

        val bulletMatch = BULLET_LIST_REGEX.matchEntire(line)
        if (bulletMatch != null) {
            flushPara()
            val indentSpaces = bulletMatch.groupValues[1].length
            val level = (indentSpaces / 2).coerceIn(0, 3)
            result.add(MarkdownBlock.BulletItem(level, bulletMatch.groupValues[2]))
            continue
        }

        if (trimmed.isEmpty()) {
            flushPara()
        } else {
            para.add(line)
        }
    }

    if (inCode) {
        result.add(MarkdownBlock.Code(codeLang, codeBuf.joinToString("\n"), isClosed = false))
    }
    flushTable()
    flushQuote()
    flushPara()
    return result
}

fun buildInlineMarkdownAnnotatedString(
    text: String,
    accentColor: Color = ArenaAccent,
    codeBgColor: Color = ArenaSecondarySurface,
    codeTextColor: Color = ArenaInfo,
    strikeColor: Color = ArenaTextSecondary
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val n = text.length
    while (i < n) {
        // Inline code `...`
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                val codeContent = text.substring(i + 1, end)
                val startIdx = length
                append(" $codeContent ")
                addStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        background = codeBgColor,
                        color = codeTextColor
                    ),
                    start = startIdx,
                    end = length
                )
                i = end + 1
                continue
            }
        }

        // Markdown link [label](url)
        if (text[i] == '[') {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    val label = text.substring(i + 1, closeBracket)
                    val url = text.substring(closeBracket + 2, closeParen).trim()
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        pushLink(
                            LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = accentColor,
                                        textDecoration = TextDecoration.Underline,
                                        fontWeight = FontWeight.Medium
                                    )
                                )
                            )
                        )
                        append(label)
                        pop()
                        i = closeParen + 1
                        continue
                    }
                }
            }
        }

        // Bold + Italic ***...***
        if (text.startsWith("***", i)) {
            val end = text.indexOf("***", i + 3)
            if (end > i + 3) {
                val startIdx = length
                append(text.substring(i + 3, end))
                addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic),
                    start = startIdx,
                    end = length
                )
                i = end + 3
                continue
            }
        }

        // Bold **...** or __...__
        if (text.startsWith("**", i) || text.startsWith("__", i)) {
            val marker = text.substring(i, i + 2)
            val end = text.indexOf(marker, i + 2)
            if (end > i + 2) {
                val inner = buildInlineMarkdownAnnotatedString(
                    text = text.substring(i + 2, end),
                    accentColor = accentColor,
                    codeBgColor = codeBgColor,
                    codeTextColor = codeTextColor,
                    strikeColor = strikeColor
                )
                val startIdx = length
                append(inner)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start = startIdx, end = length)
                i = end + 2
                continue
            }
        }

        // Strikethrough ~~...~~
        if (text.startsWith("~~", i)) {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 2) {
                val startIdx = length
                append(text.substring(i + 2, end))
                addStyle(
                    SpanStyle(textDecoration = TextDecoration.LineThrough, color = strikeColor),
                    start = startIdx,
                    end = length
                )
                i = end + 2
                continue
            }
        }

        // Italic *...* or _..._ (avoid snake_case underscores mid-word)
        if ((text[i] == '*' || (text[i] == '_' && (i == 0 || !text[i - 1].isLetterOrDigit()))) &&
            i + 1 < n && !text[i + 1].isWhitespace()
        ) {
            val marker = text[i]
            val end = text.indexOf(marker, i + 1)
            if (end > i + 1 && !text[end - 1].isWhitespace() &&
                (marker == '*' || end + 1 >= n || !text[end + 1].isLetterOrDigit())
            ) {
                val startIdx = length
                append(text.substring(i + 1, end))
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), start = startIdx, end = length)
                i = end + 1
                continue
            }
        }

        append(text[i])
        i++
    }
}

@Composable
fun RichMarkdownView(
    text: String,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
    onNotify: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val blocks = remember(text) { parseMarkdownBlocks(text) }

    val cursorAlpha = if (isStreaming) {
        val transition = rememberInfiniteTransition(label = "stream_cursor")
        val alpha by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
            label = "cursor_alpha"
        )
        alpha
    } else 0f

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Code -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ArenaBackground)
                            .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ArenaSecondarySurface)
                                .padding(start = 12.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = block.language.ifBlank { "code" }.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArenaAccent
                                )
                                if (!block.isClosed && isStreaming) {
                                    Text(
                                        text = "streaming…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArenaInfo
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    copyToClipboard(context, "Code", block.code)
                                    onNotify?.invoke("Code copied")
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy code",
                                    tint = ArenaTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = block.code,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = ArenaTextPrimary
                            )
                        }
                    }
                }

                is MarkdownBlock.Table -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, ArenaBorder, RoundedCornerShape(8.dp))
                    ) {
                        block.rows.forEachIndexed { rowIdx, cells ->
                            Row(
                                modifier = Modifier.background(
                                    when {
                                        rowIdx == 0 -> ArenaSecondarySurface
                                        rowIdx % 2 == 1 -> ArenaBackground
                                        else -> ArenaPrimarySurface
                                    }
                                )
                            ) {
                                cells.forEach { cell ->
                                    val formatted = remember(cell) { buildInlineMarkdownAnnotatedString(cell) }
                                    Text(
                                        text = formatted,
                                        style = if (rowIdx == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
                                        color = if (rowIdx == 0) ArenaTextPrimary else ArenaTextSecondary,
                                        modifier = Modifier
                                            .widthIn(min = 96.dp, max = 230.dp)
                                            .border(0.5.dp, ArenaBorder.copy(alpha = 0.5f))
                                            .padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                is MarkdownBlock.Heading -> {
                    val formatted = remember(block.text) { buildInlineMarkdownAnnotatedString(block.text) }
                    Text(
                        text = formatted,
                        style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        },
                        color = if (block.level == 1) ArenaAccent else ArenaTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                is MarkdownBlock.BlockQuote -> {
                    val formatted = remember(block.text) { buildInlineMarkdownAnnotatedString(block.text) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(ArenaSecondarySurface.copy(alpha = 0.65f))
                            .height(IntrinsicSize.Min)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(ArenaAccent)
                        )
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ArenaTextSecondary,
                            fontStyle = FontStyle.Italic,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                is MarkdownBlock.BulletItem -> {
                    val formatted = remember(block.text) { buildInlineMarkdownAnnotatedString(block.text) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.level * 14).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (block.level == 0) "•" else "◦",
                            style = MaterialTheme.typography.bodyLarge,
                            color = ArenaAccent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.bodyLarge,
                            color = ArenaTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.OrderedItem -> {
                    val formatted = remember(block.text) { buildInlineMarkdownAnnotatedString(block.text) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${block.number}.",
                            style = MaterialTheme.typography.labelLarge,
                            color = ArenaAccent,
                            fontFamily = JetBrainsMonoFontFamily,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.bodyLarge,
                            color = ArenaTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.TaskItem -> {
                    val formatted = remember(block.text) { buildInlineMarkdownAnnotatedString(block.text) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (block.checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                            contentDescription = if (block.checked) "Completed" else "Pending",
                            tint = if (block.checked) ArenaSuccess else ArenaTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (block.checked) ArenaTextSecondary else ArenaTextPrimary,
                            textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.Divider -> {
                    HorizontalDivider(
                        color = ArenaBorder,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    val formatted = remember(block.text) { buildInlineMarkdownAnnotatedString(block.text) }
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.bodyLarge,
                        color = ArenaTextPrimary
                    )
                }
            }
        }

        if (isStreaming) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.alpha(cursorAlpha)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 8.dp, height = 14.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(ArenaAccent)
                )
                if (blocks.isEmpty()) {
                    Text(
                        text = "Streaming response…",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextSecondary
                    )
                }
            }
        }
    }
}
