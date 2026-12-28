package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownRendererTest {

    @Test
    fun `parseMarkdownBlocks handles headings, paragraphs, dividers, and blockquotes`() {
        val md = """
            # Arena Overview
            Intro paragraph line 1
            line 2

            > Grounded quote line 1
            > Grounded quote line 2

            ---

            ### Subheading
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Arena Overview"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("Intro paragraph line 1\nline 2"), blocks[1])
        assertEquals(MarkdownBlock.BlockQuote("Grounded quote line 1\nGrounded quote line 2"), blocks[2])
        assertEquals(MarkdownBlock.Divider, blocks[3])
        assertEquals(MarkdownBlock.Heading(3, "Subheading"), blocks[4])
    }

    @Test
    fun `parseMarkdownBlocks handles closed and streaming unclosed code blocks`() {
        val closedMd = """
            ```kotlin
            fun greet() = "hi"
            ```
        """.trimIndent()
        val closedBlocks = parseMarkdownBlocks(closedMd)
        assertEquals(1, closedBlocks.size)
        val closedCode = closedBlocks[0] as MarkdownBlock.Code
        assertEquals("kotlin", closedCode.language)
        assertEquals("fun greet() = \"hi\"", closedCode.code)
        assertTrue(closedCode.isClosed)

        val streamingMd = """
            Here is code:
            ```python
            def run():
                print("streaming")
        """.trimIndent()
        val streamingBlocks = parseMarkdownBlocks(streamingMd)
        assertEquals(2, streamingBlocks.size)
        assertEquals(MarkdownBlock.Paragraph("Here is code:"), streamingBlocks[0])
        val openCode = streamingBlocks[1] as MarkdownBlock.Code
        assertEquals("python", openCode.language)
        assertFalse(openCode.isClosed)
        assertTrue(openCode.code.contains("print(\"streaming\")"))
    }

    @Test
    fun `parseMarkdownBlocks handles bullet, nested, ordered, and task lists`() {
        val md = """
            - Top item
              * Nested item
            1. First step
            2) Second step
            - [ ] Pending item
            - [x] Done item
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertEquals(6, blocks.size)
        assertEquals(MarkdownBlock.BulletItem(0, "Top item"), blocks[0])
        assertEquals(MarkdownBlock.BulletItem(1, "Nested item"), blocks[1])
        assertEquals(MarkdownBlock.OrderedItem(1, "First step"), blocks[2])
        assertEquals(MarkdownBlock.OrderedItem(2, "Second step"), blocks[3])
        assertEquals(MarkdownBlock.TaskItem(false, "Pending item"), blocks[4])
        assertEquals(MarkdownBlock.TaskItem(true, "Done item"), blocks[5])
    }

    @Test
    fun `parseMarkdownBlocks handles pipe tables and ignores separator row`() {
        val md = """
            | Model | Speed | Winner |
            | :--- | :---: | ---: |
            | Gemini | Fast | Yes |
            | Llama | Medium | No |
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertEquals(1, blocks.size)
        val table = blocks[0] as MarkdownBlock.Table
        assertEquals(3, table.rows.size)
        assertEquals(listOf("Model", "Speed", "Winner"), table.rows[0])
        assertEquals(listOf("Gemini", "Fast", "Yes"), table.rows[1])
        assertEquals(listOf("Llama", "Medium", "No"), table.rows[2])
    }

    @Test
    fun `buildInlineMarkdownAnnotatedString strips markers and preserves clickable links`() {
        val formatted = buildInlineMarkdownAnnotatedString(
            "Use **bold**, *italic*, ***both***, ~~old~~, `code`, and [Docs](https://developer.android.com)."
        )
        assertEquals(
            "Use bold, italic, both, old,  code , and Docs.",
            formatted.text
        )
        assertTrue(formatted.getLinkAnnotations(0, formatted.length).isNotEmpty())
        assertTrue(formatted.spanStyles.size >= 5)
    }
}
