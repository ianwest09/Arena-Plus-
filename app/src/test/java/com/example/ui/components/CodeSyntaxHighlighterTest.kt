package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeSyntaxHighlighterTest {

    @Test
    fun normalizeCodeLanguage_mapsAliasesAndDetectsBlankLanguage() {
        assertEquals("kotlin", normalizeCodeLanguage("kt"))
        assertEquals("python", normalizeCodeLanguage("py"))
        assertEquals("typescript", normalizeCodeLanguage("tsx"))
        assertEquals("bash", normalizeCodeLanguage("sh"))
        assertEquals("yaml", normalizeCodeLanguage("yml"))

        assertEquals("json", normalizeCodeLanguage("", """{"status": "ok", "count": 3}"""))
        assertEquals("xml", normalizeCodeLanguage("", """<LinearLayout android:id="@+id/root"/>"""))
        assertEquals("sql", normalizeCodeLanguage("", "SELECT id, title FROM documents WHERE id = 1;"))
        assertEquals("kotlin", normalizeCodeLanguage("", "fun greet(name: String) = name"))
        assertEquals("python", normalizeCodeLanguage("", "def add(a, b):\n    return a + b"))
    }

    @Test
    fun tokenizeCode_highlightsKotlinKeywordsAnnotationsStringsNumbersAndComments() {
        val code = """
            // Sample greeting
            @Composable
            fun Greet(count: Int = 42) {
                val msg = "hello"
                println(msg)
            }
        """.trimIndent()

        val tokens = tokenizeCode(code, "kotlin")
        fun textOf(token: SyntaxToken) = code.substring(token.start, token.end)

        assertTrue(tokens.any { it.type == SyntaxTokenType.COMMENT && textOf(it) == "// Sample greeting" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.ANNOTATION && textOf(it) == "@Composable" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "fun" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "val" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.TYPE && textOf(it) == "Int" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.NUMBER && textOf(it) == "42" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.STRING && textOf(it) == "\"hello\"" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.FUNCTION && textOf(it) == "Greet" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.FUNCTION && textOf(it) == "println" })
    }

    @Test
    fun tokenizeCode_highlightsPythonCommentsDocstringsAndKeywords() {
        val code = """
            # helper
            def square(x):
                ${"\"\"\""}Return x squared.${"\"\"\""}
                return x * x
        """.trimIndent()

        val tokens = tokenizeCode(code, "python")
        fun textOf(token: SyntaxToken) = code.substring(token.start, token.end)

        assertTrue(tokens.any { it.type == SyntaxTokenType.COMMENT && textOf(it) == "# helper" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "def" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "return" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.FUNCTION && textOf(it) == "square" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.COMMENT && textOf(it).contains("Return x squared") })
    }

    @Test
    fun tokenizeCode_distinguishesJsonPropertiesFromStringValues() {
        val code = """{"name": "Arena", "active": true, "score": 99.5}"""
        val tokens = tokenizeCode(code, "json")
        fun textOf(token: SyntaxToken) = code.substring(token.start, token.end)

        assertTrue(tokens.any { it.type == SyntaxTokenType.PROPERTY && textOf(it) == "\"name\"" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.STRING && textOf(it) == "\"Arena\"" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.PROPERTY && textOf(it) == "\"active\"" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "true" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.NUMBER && textOf(it) == "99.5" })
    }

    @Test
    fun tokenizeCode_handlesSqlCaseInsensitiveKeywordsAndDashComments() {
        val code = "-- Fetch rows\nselect title from documents where id = 7"
        val tokens = tokenizeCode(code, "sql")
        fun textOf(token: SyntaxToken) = code.substring(token.start, token.end)

        assertTrue(tokens.any { it.type == SyntaxTokenType.COMMENT && textOf(it) == "-- Fetch rows" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "select" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "from" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.KEYWORD && textOf(it) == "where" })
        assertTrue(tokens.any { it.type == SyntaxTokenType.NUMBER && textOf(it) == "7" })
    }

    @Test
    fun highlightCodeAnnotatedString_preservesExactSourceTextAndAppliesSpans() {
        val code = "const total = 10 + 5; // sum"
        val highlighted = highlightCodeAnnotatedString(code, "javascript")
        assertEquals(code, highlighted.text)
        assertTrue(highlighted.spanStyles.size >= 4)
    }
}
