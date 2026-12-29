package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*
import kotlinx.coroutines.delay

enum class SyntaxTokenType {
    COMMENT,
    STRING,
    NUMBER,
    ANNOTATION,
    KEYWORD,
    TYPE,
    FUNCTION,
    PROPERTY,
    OPERATOR,
    PLAIN
}

data class SyntaxToken(
    val start: Int,
    val end: Int,
    val type: SyntaxTokenType
)

private val KOTLIN_KEYWORDS = setOf(
    "fun", "val", "var", "class", "interface", "object", "data", "sealed", "enum", "annotation",
    "open", "abstract", "override", "private", "protected", "public", "internal", "const",
    "inline", "crossinline", "noinline", "reified", "suspend", "tailrec", "operator", "infix",
    "companion", "init", "constructor", "this", "super", "if", "else", "when", "for", "while",
    "do", "break", "continue", "return", "throw", "try", "catch", "finally", "in", "is", "as",
    "null", "true", "false", "package", "import", "typealias", "by", "where", "out", "lateinit"
)

private val JAVA_KEYWORDS = setOf(
    "public", "private", "protected", "class", "interface", "enum", "record", "extends",
    "implements", "static", "final", "abstract", "synchronized", "volatile", "native", "void",
    "int", "long", "double", "float", "boolean", "char", "byte", "short", "var", "new",
    "return", "if", "else", "switch", "case", "default", "for", "while", "do", "break",
    "continue", "try", "catch", "finally", "throw", "throws", "this", "super", "null", "true",
    "false", "package", "import", "instanceof"
)

private val PYTHON_KEYWORDS = setOf(
    "def", "class", "return", "if", "elif", "else", "for", "while", "break", "continue", "pass",
    "import", "from", "as", "try", "except", "finally", "raise", "with", "yield", "lambda",
    "and", "or", "not", "in", "is", "None", "True", "False", "async", "await", "global",
    "nonlocal", "del", "assert", "match", "case", "self", "cls"
)

private val JS_TS_KEYWORDS = setOf(
    "function", "const", "let", "var", "class", "extends", "implements", "interface", "type",
    "enum", "namespace", "export", "import", "from", "default", "return", "if", "else", "switch",
    "case", "for", "while", "do", "break", "continue", "try", "catch", "finally", "throw",
    "new", "this", "super", "typeof", "instanceof", "in", "of", "void", "delete", "async",
    "await", "yield", "null", "undefined", "true", "false", "public", "private", "protected",
    "readonly", "static", "as", "is", "keyof"
)

private val SQL_KEYWORDS = setOf(
    "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create",
    "table", "index", "view", "drop", "alter", "add", "column", "join", "inner", "left", "right",
    "outer", "full", "on", "group", "by", "order", "asc", "desc", "having", "limit", "offset",
    "union", "all", "distinct", "as", "and", "or", "not", "null", "is", "in", "like", "between",
    "exists", "case", "when", "then", "else", "end", "primary", "key", "foreign", "references",
    "unique", "default", "constraint", "count", "sum", "avg", "min", "max", "coalesce", "true", "false"
)

private val BASH_KEYWORDS = setOf(
    "if", "then", "elif", "else", "fi", "for", "while", "until", "do", "done", "case", "esac",
    "in", "function", "return", "exit", "export", "local", "readonly", "echo", "cd", "pwd", "ls",
    "cat", "grep", "awk", "sed", "curl", "wget", "git", "docker", "chmod", "chown", "mkdir",
    "rm", "cp", "mv", "sudo", "source", "true", "false", "unset", "shift", "set"
)

private val RUST_GO_C_KEYWORDS = setOf(
    "fn", "func", "let", "mut", "const", "var", "struct", "enum", "trait", "impl", "type",
    "interface", "pub", "mod", "use", "package", "import", "return", "if", "else", "match",
    "switch", "case", "default", "for", "while", "loop", "break", "continue", "in", "as", "ref",
    "move", "async", "await", "unsafe", "where", "defer", "go", "chan", "select", "range",
    "map", "make", "new", "nil", "null", "true", "false", "void", "int", "float", "double",
    "char", "bool", "static", "extern", "typedef", "sizeof", "include", "define", "auto", "class",
    "namespace", "template", "typename", "public", "private", "protected", "virtual", "override",
    "try", "catch", "throw", "nullptr"
)

private val JSON_YAML_KEYWORDS = setOf("true", "false", "null", "yes", "no", "on", "off")

private val SWIFT_DART_KEYWORDS = setOf(
    "func", "var", "let", "final", "const", "class", "struct", "enum", "protocol", "extension",
    "mixin", "abstract", "implements", "extends", "with", "override", "static", "private",
    "public", "internal", "fileprivate", "open", "guard", "if", "else", "switch", "case",
    "default", "for", "in", "while", "repeat", "do", "break", "continue", "return", "throw",
    "throws", "try", "catch", "finally", "async", "await", "yield", "import", "export", "part",
    "late", "required", "factory", "self", "super", "this", "nil", "null", "true", "false", "is", "as"
)

private val BUILTIN_TYPES = setOf(
    "Int", "Long", "Short", "Byte", "Double", "Float", "Boolean", "Char", "String", "Unit",
    "Any", "Nothing", "List", "MutableList", "Set", "MutableSet", "Map", "MutableMap", "Array",
    "Flow", "StateFlow", "Sequence", "Pair", "Triple", "Result", "Modifier", "Color", "Dp",
    "Sp", "Context", "Intent", "Uri", "Promise", "Record", "Partial", "Option", "Vec", "Box",
    "str", "int", "float", "bool", "dict", "list", "tuple", "set", "bytes", "i32", "i64",
    "u32", "u64", "usize", "f32", "f64", "string", "number", "boolean", "object", "array", "void"
)

fun normalizeCodeLanguage(raw: String, code: String = ""): String {
    val clean = raw.trim().lowercase().substringBefore(' ')
    if (clean.isNotEmpty()) {
        return when (clean) {
            "kt", "kts", "kotlin" -> "kotlin"
            "java" -> "java"
            "py", "python", "python3" -> "python"
            "js", "jsx", "mjs", "cjs", "javascript" -> "javascript"
            "ts", "tsx", "typescript" -> "typescript"
            "json", "jsonc", "json5" -> "json"
            "sql", "sqlite", "postgres", "postgresql", "mysql" -> "sql"
            "sh", "bash", "shell", "zsh", "console", "terminal" -> "bash"
            "xml", "html", "htm", "svg", "xhtml" -> "xml"
            "yaml", "yml" -> "yaml"
            "css", "scss", "sass", "less" -> "css"
            "rs", "rust" -> "rust"
            "go", "golang" -> "go"
            "c", "h", "cpp", "cc", "cxx", "c++", "hpp" -> "cpp"
            "swift" -> "swift"
            "dart" -> "dart"
            "md", "markdown" -> "markdown"
            "rb", "ruby" -> "ruby"
            "php" -> "php"
            "toml", "ini", "properties" -> "yaml"
            "gradle", "groovy" -> "kotlin"
            else -> clean
        }
    }
    return detectCodeLanguage(code)
}

internal fun detectCodeLanguage(code: String): String {
    val trimmed = code.trim()
    if (trimmed.isEmpty()) return "text"
    return when {
        (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
            (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.contains("\":")) -> "json"
        trimmed.startsWith("<?xml") || trimmed.startsWith("<!DOCTYPE") ||
            Regex("^<[a-zA-Z][\\w:-]*[\\s>]").containsMatchIn(trimmed) -> "xml"
        Regex("^(SELECT|INSERT|UPDATE|DELETE|CREATE|ALTER|DROP)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(trimmed) -> "sql"
        Regex("\\bfun\\s+\\w+\\s*\\(|\\bval\\s+\\w+|@Composable\\b").containsMatchIn(trimmed) -> "kotlin"
        Regex("\\bdef\\s+\\w+\\s*\\(|\\bfrom\\s+\\w+\\s+import\\b").containsMatchIn(trimmed) -> "python"
        Regex("\\b(const|let)\\s+\\w+\\s*=|console\\.log\\(").containsMatchIn(trimmed) -> "javascript"
        trimmed.startsWith("#!/bin/") || trimmed.startsWith("$ ") -> "bash"
        else -> "text"
    }
}

private fun keywordsFor(lang: String): Set<String> = when (lang) {
    "kotlin" -> KOTLIN_KEYWORDS
    "java" -> JAVA_KEYWORDS
    "python", "ruby" -> PYTHON_KEYWORDS
    "javascript", "typescript", "php" -> JS_TS_KEYWORDS
    "sql" -> SQL_KEYWORDS
    "bash" -> BASH_KEYWORDS
    "rust", "go", "cpp" -> RUST_GO_C_KEYWORDS
    "swift", "dart" -> SWIFT_DART_KEYWORDS
    "json", "yaml" -> JSON_YAML_KEYWORDS
    else -> emptySet()
}

private fun supportsHashComments(lang: String): Boolean =
    lang in setOf("python", "bash", "yaml", "ruby", "php")

private fun supportsSlashComments(lang: String): Boolean =
    lang in setOf("kotlin", "java", "javascript", "typescript", "json", "rust", "go", "cpp", "css", "swift", "dart", "php")

private fun supportsDashComments(lang: String): Boolean = lang == "sql"

private fun isIdentStart(c: Char): Boolean = c.isLetter() || c == '_' || c == '$'
private fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'

/**
 * Fast, deterministic single-pass syntax tokenizer suitable for streaming code blocks.
 * Pure Kotlin (no Android/Compose runtime dependencies) for direct JVM unit testing.
 */
fun tokenizeCode(code: String, rawLanguage: String): List<SyntaxToken> {
    if (code.isEmpty()) return emptyList()
    val lang = normalizeCodeLanguage(rawLanguage, code)
    val keywords = keywordsFor(lang)
    val hashComments = supportsHashComments(lang)
    val slashComments = supportsSlashComments(lang)
    val dashComments = supportsDashComments(lang)
    val isCaseInsensitive = lang == "sql"
    val tokens = mutableListOf<SyntaxToken>()

    var i = 0
    val n = code.length

    while (i < n) {
        val c = code[i]

        // Line comments: //, --, #
        if ((slashComments && c == '/' && i + 1 < n && code[i + 1] == '/') ||
            (dashComments && c == '-' && i + 1 < n && code[i + 1] == '-') ||
            (hashComments && c == '#')
        ) {
            val start = i
            while (i < n && code[i] != '\n') i++
            tokens.add(SyntaxToken(start, i, SyntaxTokenType.COMMENT))
            continue
        }

        // Block comments: /* ... */
        if (slashComments && c == '/' && i + 1 < n && code[i + 1] == '*') {
            val start = i
            i += 2
            while (i < n && !(code[i] == '*' && i + 1 < n && code[i + 1] == '/')) i++
            i = (i + 2).coerceAtMost(n)
            tokens.add(SyntaxToken(start, i, SyntaxTokenType.COMMENT))
            continue
        }

        // HTML/XML comments: <!-- ... -->
        if (lang == "xml" && code.startsWith("<!--", i)) {
            val start = i
            val end = code.indexOf("-->", i + 4)
            i = if (end >= 0) end + 3 else n
            tokens.add(SyntaxToken(start, i, SyntaxTokenType.COMMENT))
            continue
        }

        // Python / Kotlin triple-quoted strings
        if ((c == '"' || c == '\'') && i + 2 < n && code[i + 1] == c && code[i + 2] == c) {
            val quote = code.substring(i, i + 3)
            val start = i
            i += 3
            while (i < n) {
                if (code.startsWith(quote, i)) {
                    i += 3
                    break
                }
                i++
            }
            val type = if (lang == "python") SyntaxTokenType.COMMENT else SyntaxTokenType.STRING
            tokens.add(SyntaxToken(start, i.coerceAtMost(n), type))
            continue
        }

        // Strings: "...", '...', `...`
        if (c == '"' || c == '\'' || (c == '`' && lang in setOf("javascript", "typescript", "go", "bash", "sql"))) {
            val quote = c
            val start = i
            i++
            while (i < n) {
                val ch = code[i]
                if (ch == '\\' && i + 1 < n) {
                    i += 2
                    continue
                }
                if (ch == quote) {
                    i++
                    break
                }
                if (ch == '\n' && quote != '`') break
                i++
            }
            // JSON property key detection: "key" followed by optional whitespace and ':'
            var tokenType = SyntaxTokenType.STRING
            if (lang == "json" || lang == "yaml" || lang == "javascript" || lang == "typescript") {
                var look = i
                while (look < n && (code[look] == ' ' || code[look] == '\t')) look++
                if (look < n && code[look] == ':') {
                    tokenType = SyntaxTokenType.PROPERTY
                }
            }
            tokens.add(SyntaxToken(start, i, tokenType))
            continue
        }

        // Annotations & decorators (@Composable, @Override) or C preprocessor (#include)
        if ((c == '@' || (lang == "cpp" && c == '#')) && i + 1 < n && isIdentStart(code[i + 1])) {
            val start = i
            i++
            while (i < n && (isIdentPart(code[i]) || code[i] == '.')) i++
            tokens.add(SyntaxToken(start, i, SyntaxTokenType.ANNOTATION))
            continue
        }

        // XML/HTML tags: <TagName, </TagName
        if (lang == "xml" && c == '<') {
            val start = i
            i++
            if (i < n && code[i] == '/') i++
            if (i < n && (code[i].isLetter() || code[i] == '_' || code[i] == '?')) {
                val tagStart = i
                while (i < n && (code[i].isLetterOrDigit() || code[i] == ':' || code[i] == '-' || code[i] == '_' || code[i] == '.')) {
                    i++
                }
                tokens.add(SyntaxToken(start, tagStart, SyntaxTokenType.OPERATOR))
                tokens.add(SyntaxToken(tagStart, i, SyntaxTokenType.KEYWORD))
                continue
            } else {
                tokens.add(SyntaxToken(start, i, SyntaxTokenType.OPERATOR))
                continue
            }
        }

        // Numbers: 0xFF, 123.45, 42L, 0b101
        if (c.isDigit() && (i == 0 || !isIdentPart(code[i - 1]))) {
            val start = i
            if (c == '0' && i + 1 < n && (code[i + 1] == 'x' || code[i + 1] == 'X' || code[i + 1] == 'b' || code[i + 1] == 'B')) {
                i += 2
                while (i < n && (code[i].isLetterOrDigit() || code[i] == '_')) i++
            } else {
                while (i < n && (code[i].isDigit() || code[i] == '_')) i++
                if (i + 1 < n && code[i] == '.' && code[i + 1].isDigit()) {
                    i++
                    while (i < n && (code[i].isDigit() || code[i] == '_')) i++
                }
                if (i < n && (code[i] == 'e' || code[i] == 'E')) {
                    i++
                    if (i < n && (code[i] == '+' || code[i] == '-')) i++
                    while (i < n && code[i].isDigit()) i++
                }
                if (i < n && code[i] in setOf('L', 'l', 'f', 'F', 'd', 'D', 'u', 'U')) i++
            }
            tokens.add(SyntaxToken(start, i, SyntaxTokenType.NUMBER))
            continue
        }

        // Identifiers, keywords, types, properties, function calls
        if (isIdentStart(c)) {
            val start = i
            while (i < n && isIdentPart(code[i])) i++
            val word = code.substring(start, i)
            val lookup = if (isCaseInsensitive) word.lowercase() else word
            var nextNonWs = i
            while (nextNonWs < n && (code[nextNonWs] == ' ' || code[nextNonWs] == '\t')) nextNonWs++

            val type = when {
                lang == "yaml" && nextNonWs < n && code[nextNonWs] == ':' -> SyntaxTokenType.PROPERTY
                lang == "css" && nextNonWs < n && code[nextNonWs] == ':' -> SyntaxTokenType.PROPERTY
                lookup in keywords -> SyntaxTokenType.KEYWORD
                word in BUILTIN_TYPES -> SyntaxTokenType.TYPE
                nextNonWs < n && code[nextNonWs] == '(' -> SyntaxTokenType.FUNCTION
                word.first().isUpperCase() && word.any { it.isLowerCase() } -> SyntaxTokenType.TYPE
                lang == "xml" && nextNonWs < n && code[nextNonWs] == '=' -> SyntaxTokenType.PROPERTY
                else -> SyntaxTokenType.PLAIN
            }
            if (type != SyntaxTokenType.PLAIN) {
                tokens.add(SyntaxToken(start, i, type))
            }
            continue
        }

        // Operators and key delimiters
        if (c in "=+-*/%<>!&|^~?:") {
            tokens.add(SyntaxToken(i, i + 1, SyntaxTokenType.OPERATOR))
            i++
            continue
        }

        i++
    }

    return tokens
}

private fun spanStyleFor(type: SyntaxTokenType): SpanStyle = when (type) {
    SyntaxTokenType.COMMENT -> SpanStyle(color = SyntaxComment, fontStyle = FontStyle.Italic)
    SyntaxTokenType.STRING -> SpanStyle(color = SyntaxString)
    SyntaxTokenType.NUMBER -> SpanStyle(color = SyntaxNumber)
    SyntaxTokenType.ANNOTATION -> SpanStyle(color = SyntaxAnnotation)
    SyntaxTokenType.KEYWORD -> SpanStyle(color = SyntaxKeyword, fontWeight = FontWeight.Medium)
    SyntaxTokenType.TYPE -> SpanStyle(color = SyntaxType)
    SyntaxTokenType.FUNCTION -> SpanStyle(color = SyntaxFunction)
    SyntaxTokenType.PROPERTY -> SpanStyle(color = SyntaxProperty)
    SyntaxTokenType.OPERATOR -> SpanStyle(color = SyntaxOperator)
    SyntaxTokenType.PLAIN -> SpanStyle(color = SyntaxPlain)
}

fun highlightCodeAnnotatedString(code: String, rawLanguage: String): AnnotatedString {
    val tokens = tokenizeCode(code, rawLanguage)
    return buildAnnotatedString {
        append(code)
        tokens.forEach { token ->
            if (token.end > token.start && token.end <= code.length) {
                addStyle(spanStyleFor(token.type), start = token.start, end = token.end)
            }
        }
    }
}

private fun languageDotColor(normalizedLang: String): Color = when (normalizedLang) {
    "kotlin" -> ArenaPurple
    "java" -> ArenaWarning
    "python" -> ArenaInfo
    "javascript", "typescript" -> SyntaxNumber
    "json", "yaml" -> ArenaSuccess
    "sql" -> ArenaAccent
    "bash" -> ArenaSuccess
    "xml", "css" -> ArenaError
    "rust", "cpp", "go" -> ArenaInfo
    else -> ArenaTextSecondary
}

@Composable
fun HighlightedCodeBlockCard(
    language: String,
    code: String,
    isClosed: Boolean,
    isStreaming: Boolean,
    onNotify: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var copied by remember(code) { mutableStateOf(false) }
    var wrapLines by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000L)
            copied = false
        }
    }

    val normalizedLang = remember(language, code) { normalizeCodeLanguage(language, code) }
    val displayLang = remember(language, normalizedLang) {
        if (language.isNotBlank()) language.trim().uppercase()
        else if (normalizedLang != "text") normalizedLang.uppercase()
        else "CODE"
    }
    val highlighted = remember(code, normalizedLang) {
        highlightCodeAnnotatedString(code, normalizedLang)
    }
    val lineCount = remember(code) {
        if (code.isEmpty()) 0 else code.count { it == '\n' } + 1
    }
    val showGutter = lineCount >= 2 && !wrapLines

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SyntaxBackground)
            .border(1.dp, ArenaBorder, RoundedCornerShape(10.dp))
            .testTag("code_block_container")
    ) {
        // IDE Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SyntaxHeaderBackground)
                .padding(start = 12.dp, end = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(languageDotColor(normalizedLang))
                )
                Text(
                    text = displayLang,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArenaTextPrimary
                )
                if (lineCount > 0) {
                    Text(
                        text = if (lineCount == 1) "1 line" else "$lineCount lines",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaTextTertiary
                    )
                }
                if (!isClosed && isStreaming) {
                    Text(
                        text = "streaming…",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaInfo
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Line wrap toggle (48.dp touch target)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { wrapLines = !wrapLines }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .semantics { contentDescription = if (wrapLines) "Disable line wrap" else "Wrap long lines" }
                        .testTag("code_wrap_toggle")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.WrapText,
                        contentDescription = null,
                        tint = if (wrapLines) ArenaAccent else ArenaTextTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // Copy-to-clipboard pill (48.dp touch target via minimumInteractiveComponentSize)
                Surface(
                    color = if (copied) ArenaSuccessContainer else ArenaSecondarySurface,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (copied) ArenaSuccess.copy(alpha = 0.6f) else ArenaBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            copyToClipboard(context, "Code ($displayLang)", code)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            copied = true
                            onNotify?.invoke("Copied $displayLang code")
                        }
                        .testTag("code_copy_btn")
                ) {
                    AnimatedContent(
                        targetState = copied,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "code_copy_state"
                    ) { isCopied ->
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (isCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = if (isCopied) "Code copied" else "Copy code",
                                tint = if (isCopied) ArenaSuccess else ArenaAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isCopied) "Copied" else "Copy",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (isCopied) ArenaSuccess else ArenaTextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Hairline divider between header and code body
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ArenaBorder.copy(alpha = 0.7f))
        )

        // Code Body with optional aligned line-number gutter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.Top
        ) {
            if (showGutter) {
                val gutterText = remember(lineCount) {
                    (1..lineCount).joinToString("\n")
                }
                Box(
                    modifier = Modifier
                        .background(SyntaxGutterBackground)
                        .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)
                ) {
                    Text(
                        text = gutterText,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.5.sp,
                        lineHeight = 18.5.sp,
                        color = ArenaTextTertiary.copy(alpha = 0.85f),
                        textAlign = TextAlign.End
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(ArenaBorder.copy(alpha = 0.4f))
                )
            }

            val codeModifier = if (wrapLines) {
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            } else {
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            }

            Box(modifier = codeModifier) {
                Text(
                    text = highlighted,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.5.sp,
                    lineHeight = 18.5.sp,
                    color = SyntaxPlain,
                    softWrap = wrapLines
                )
            }
        }
    }
}
