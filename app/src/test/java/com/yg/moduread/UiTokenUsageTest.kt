package com.yg.moduread

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 防止 UI 源码绕过 Design.kt / Theme.kt 中定义的设计令牌。
 *
 * 基线采用 occurrence 多重集：路径、规则或字面值不同都算新用法；同一用法重复增加也会失败。
 * 注释、普通字符串、raw string 与字符字面量不属于可执行 UI 用法，不参与扫描。
 */
class UiTokenUsageTest {

    @Test
    fun uiTokenOccurrencesDoNotExceedCheckedInBaseline() {
        val projectRoot = findProjectRoot()
        val uiRoot = projectRoot.resolve(UI_SOURCE_DIRECTORY)
        val baselinePath = projectRoot.resolve(BASELINE_FILE)
        val baseline = readBaseline(baselinePath)
        val current = scanUiSources(uiRoot)
        val regressions = findRegressions(current, baseline)

        assertTrue(
            buildString {
                appendLine("UI token usage exceeded the checked-in baseline:")
                regressions.forEach { regression ->
                    appendLine(
                        "${regression.key.path}: ${regression.key.rule} '${regression.key.literal}' " +
                            "(current=${regression.currentCount}, baseline=${regression.baselineCount})"
                    )
                }
            },
            regressions.isEmpty()
        )
    }

    @Test
    fun scannerFindsDimensionsColorsOpacityAndRepeatedOccurrences() {
        val occurrences = scanSource(
            "NewScreen.kt",
            """
                val first = 12.dp
                val second = 12.dp
                val text = 15.sp
                val tint = Color(0xFF123456)
                val faded = color.copy(alpha = 0.4f)
                val modifier = Modifier.alpha(.6f)
                val interpolated = "size=${'$'}{18.dp}"
                // 90.dp and Color(0xFF000000) are comments, not UI uses.
                val label = "100.sp Color(0xFF000000) alpha = 0.9f"
            """.trimIndent()
        )

        assertEquals(2, occurrences.count { it.rule == RULE_DIMENSION && it.literal == "12.dp" })
        assertEquals(1, occurrences.count { it.rule == RULE_DIMENSION && it.literal == "15.sp" })
        assertEquals(1, occurrences.count { it.rule == RULE_DIMENSION && it.literal == "18.dp" })
        assertEquals(1, occurrences.count { it.rule == RULE_COLOR && it.literal == "0xFF123456" })
        assertEquals(1, occurrences.count { it.rule == RULE_OPACITY && it.literal == "0.4f" })
        assertEquals(1, occurrences.count { it.rule == RULE_OPACITY && it.literal == ".6f" })
    }

    @Test
    fun additionsAndDuplicateGrowthAreReportedPerPathRuleAndLiteral() {
        val existing = TokenOccurrence("Existing.kt", RULE_DIMENSION, "12.dp")
        val newFileUse = TokenOccurrence("NewScreen.kt", RULE_COLOR, "0xFF123456")
        val regressions = findRegressions(
            current = listOf(existing, existing, newFileUse),
            baseline = listOf(existing)
        )

        assertEquals(
            listOf(
                Regression(existing, currentCount = 2, baselineCount = 1),
                Regression(newFileUse, currentCount = 1, baselineCount = 0)
            ),
            regressions
        )
    }

    private fun scanUiSources(uiRoot: Path): List<TokenOccurrence> {
        require(Files.isDirectory(uiRoot)) { "UI source directory does not exist: $uiRoot" }
        return Files.walk(uiRoot).use { paths ->
            paths.iterator().asSequence()
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".kt") }
                .filter { uiRoot.relativize(it).toPortablePath() !in EXCLUDED_TOKEN_PATHS }
                .sortedBy { uiRoot.relativize(it).toPortablePath() }
                .flatMap { file ->
                    val relativePath = uiRoot.relativize(file).toPortablePath()
                    scanSource(relativePath, String(Files.readAllBytes(file), StandardCharsets.UTF_8)).asSequence()
                }
                .toList()
        }
    }

    private fun scanSource(relativePath: String, source: String): List<TokenOccurrence> {
        val code = maskCommentsAndLiterals(source)
        val occurrences = mutableListOf<TokenOccurrence>()

        DIMENSION_PATTERN.findAll(code).forEach { match ->
            occurrences += TokenOccurrence(
                relativePath,
                RULE_DIMENSION,
                "${match.groupValues[1]}.${match.groupValues[2]}"
            )
        }
        COLOR_PATTERN.findAll(code).forEach { match ->
            occurrences += TokenOccurrence(relativePath, RULE_COLOR, match.groupValues[1])
        }
        ALPHA_ASSIGNMENT_PATTERN.findAll(code).forEach { match ->
            occurrences += TokenOccurrence(relativePath, RULE_OPACITY, match.groupValues[1])
        }
        ALPHA_CALL_PATTERN.findAll(code).forEach { match ->
            occurrences += TokenOccurrence(relativePath, RULE_OPACITY, match.groupValues[1])
        }
        return occurrences
    }

    /** Masks comments and literal bodies while preserving source offsets and line breaks. */
    private fun maskCommentsAndLiterals(source: String): String {
        val chars = source.toCharArray()

        fun mask(from: Int, until: Int) {
            for (position in from until until) {
                if (chars[position] != '\n' && chars[position] != '\r') chars[position] = ' '
            }
        }

        fun skipQuoted(start: Int, quote: Char, raw: Boolean = false): Int {
            val delimiterLength = if (raw) 3 else 1
            var cursor = start + delimiterLength
            while (cursor < source.length) {
                when {
                    raw && source.startsWith("\"\"\"", cursor) -> return cursor + 3
                    !raw && source[cursor] == '\\' -> cursor = (cursor + 2).coerceAtMost(source.length)
                    !raw && source[cursor] == quote -> return cursor + 1
                    else -> cursor++
                }
            }
            return source.length
        }

        fun skipBlockComment(start: Int): Int {
            var cursor = start + 2
            var depth = 1
            while (cursor < source.length && depth > 0) {
                when {
                    source.startsWith("/*", cursor) -> {
                        depth++
                        cursor += 2
                    }
                    source.startsWith("*/", cursor) -> {
                        depth--
                        cursor += 2
                    }
                    else -> cursor++
                }
            }
            return cursor
        }

        fun findInterpolationEnd(start: Int): Int {
            var cursor = start
            var braceDepth = 1
            while (cursor < source.length && braceDepth > 0) {
                when {
                    source.startsWith("//", cursor) -> {
                        cursor += 2
                        while (cursor < source.length && source[cursor] != '\n' && source[cursor] != '\r') cursor++
                    }
                    source.startsWith("/*", cursor) -> cursor = skipBlockComment(cursor)
                    source.startsWith("\"\"\"", cursor) -> cursor = skipQuoted(cursor, '"', raw = true)
                    source[cursor] == '"' || source[cursor] == '\'' -> cursor = skipQuoted(cursor, source[cursor])
                    source[cursor] == '{' -> {
                        braceDepth++
                        cursor++
                    }
                    source[cursor] == '}' -> {
                        braceDepth--
                        if (braceDepth > 0) cursor++
                    }
                    else -> cursor++
                }
            }
            return cursor
        }

        fun maskString(start: Int, raw: Boolean): Int {
            val delimiterLength = if (raw) 3 else 1
            var cursor = start + delimiterLength
            var segmentStart = start
            while (cursor < source.length) {
                when {
                    raw && source.startsWith("\"\"\"", cursor) -> {
                        val end = cursor + 3
                        mask(segmentStart, end)
                        return end
                    }
                    !raw && source[cursor] == '\\' -> cursor = (cursor + 2).coerceAtMost(source.length)
                    !raw && source[cursor] == '"' -> {
                        val end = cursor + 1
                        mask(segmentStart, end)
                        return end
                    }
                    source[cursor] == '$' && cursor + 1 < source.length && source[cursor + 1] == '{' -> {
                        val expressionStart = cursor + 2
                        val expressionEnd = findInterpolationEnd(expressionStart)
                        if (expressionEnd >= source.length) {
                            mask(segmentStart, source.length)
                            return source.length
                        }
                        mask(segmentStart, expressionStart)
                        val expression = maskCommentsAndLiterals(source.substring(expressionStart, expressionEnd))
                        expression.forEachIndexed { offset, char -> chars[expressionStart + offset] = char }
                        mask(expressionEnd, expressionEnd + 1)
                        cursor = expressionEnd + 1
                        segmentStart = cursor
                    }
                    else -> cursor++
                }
            }
            mask(segmentStart, source.length)
            return source.length
        }

        var index = 0
        while (index < source.length) {
            when {
                source.startsWith("//", index) -> {
                    val start = index
                    index += 2
                    while (index < source.length && source[index] != '\n' && source[index] != '\r') index++
                    mask(start, index)
                }
                source.startsWith("/*", index) -> {
                    val start = index
                    index = skipBlockComment(index)
                    mask(start, index)
                }
                source.startsWith("\"\"\"", index) -> index = maskString(index, raw = true)
                source[index] == '"' -> index = maskString(index, raw = false)
                source[index] == '\'' -> {
                    val end = skipQuoted(index, '\'')
                    mask(index, end)
                    index = end
                }
                else -> index++
            }
        }
        return String(chars)
    }
    private fun readBaseline(path: Path): List<TokenOccurrence> {
        require(Files.isRegularFile(path)) { "UI token baseline does not exist: $path" }
        return Files.readAllLines(path, StandardCharsets.UTF_8)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val fields = line.split('\t', limit = 3)
                require(fields.size == 3) { "Malformed UI token baseline row: $line" }
                TokenOccurrence(fields[0], fields[1], fields[2])
            }
            .toList()
    }

    private fun findRegressions(
        current: List<TokenOccurrence>,
        baseline: List<TokenOccurrence>
    ): List<Regression> {
        val baselineCounts = baseline.groupingBy { it }.eachCount()
        return current.groupingBy { it }
            .eachCount()
            .mapNotNull { (key, currentCount) ->
                val baselineCount = baselineCounts[key] ?: 0
                if (currentCount > baselineCount) Regression(key, currentCount, baselineCount) else null
            }
            .sortedWith(compareBy({ it.key.path }, { it.key.rule }, { it.key.literal }))
    }

    private fun findProjectRoot(): Path {
        var directory: Path? = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        while (directory != null) {
            if (Files.isDirectory(directory.resolve(UI_SOURCE_DIRECTORY))) return directory
            directory = directory.parent
        }
        error("Could not locate $UI_SOURCE_DIRECTORY above ${System.getProperty("user.dir")}")
    }

    private fun Path.toPortablePath(): String = toString().replace('\\', '/')

    private data class TokenOccurrence(val path: String, val rule: String, val literal: String)
    private data class Regression(val key: TokenOccurrence, val currentCount: Int, val baselineCount: Int)

    private companion object {
        const val UI_SOURCE_DIRECTORY = "app/src/main/java/com/yg/moduread/ui"
        const val BASELINE_FILE = "app/src/test/resources/ui-token-baseline.txt"
        const val RULE_DIMENSION = "dimension"
        const val RULE_COLOR = "color"
        const val RULE_OPACITY = "opacity"
        val EXCLUDED_TOKEN_PATHS = setOf("Design.kt", "Theme.kt")

        val DIMENSION_PATTERN = Regex(
            """(?<![\w.])((?:\d[\d_]*(?:\.\d[\d_]*)?|\.\d[\d_]*)(?:[fF])?)\s*(?:\.\s*|\s+)(dp|sp)\b"""
        )
        val COLOR_PATTERN = Regex(
            """\bColor\s*\(\s*(0[xX][0-9a-fA-F_]+(?:[uU](?:[lL])?|[lL])?)"""
        )
        private const val OPACITY_NUMBER = "((?:\\d[\\d_]*(?:\\.[\\d_]*)?|\\.[\\d_]+)(?:[fF])?)"
        val ALPHA_ASSIGNMENT_PATTERN = Regex("""\balpha\s*=\s*$OPACITY_NUMBER""")
        val ALPHA_CALL_PATTERN = Regex("""\balpha\s*\(\s*$OPACITY_NUMBER\s*\)""")
    }
}
