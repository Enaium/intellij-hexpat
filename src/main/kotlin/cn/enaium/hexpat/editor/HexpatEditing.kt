/*
 * Copyright 2026 Enaium
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package cn.enaium.hexpat.editor

import com.intellij.openapi.editor.Document

internal enum class HexpatLexicalState {
    CODE,
    LINE_COMMENT,
    BLOCK_COMMENT,
    STRING,
    CHAR,
}

internal enum class BeforeTypedResult {
    CONTINUE,
    SKIP_OVER,
}

/**
 * Pure editor typing helpers shared by the typed handler and smart enter
 * processor. Kept independent from Swing editors so they can be unit-tested
 * against an IntelliJ [Document].
 */
internal object HexpatEditing {
    private val PAIRS = mapOf(
        '(' to ')',
        '[' to ']',
        '{' to '}',
        '"' to '"',
        '\'' to '\'',
    )

    // Includes closing delimiters and semicolons so typing over an
    // auto-completed delimiter skips it instead of duplicating it.
    private val SKIP_OVER_CHARS = setOf(')', ']', '}', '"', '\'', ';')

    private val SELECTION_WRAPPERS: Map<Char, Pair<Char, Char>> = buildMap {
        for ((opener, closer) in PAIRS) {
            put(opener, opener to closer)
            put(closer, opener to closer)
        }
    }

    private val DECLARATION_KEYWORDS = setOf(
        "struct",
        "union",
        "enum",
        "bitfield",
        "fn",
    )

    private val NON_SEMICOLON_LINE_START = setOf(
        "if",
        "else",
        "while",
        "for",
        "match",
        "try",
        "catch",
        "struct",
        "union",
        "enum",
        "bitfield",
        "fn",
        "namespace",
    )

    private val INCOMPLETE_LINE_ENDINGS = setOf(
        '{', ',', '(', '[', ':', '=', '+', '-', '*', '/', '%', '<', '>', '&', '|', '?', '.',
    )

    /**
     * Lexical state immediately before [offset], enough to avoid auto-pairing
     * or closing doc comments inside comments and string/char literals.
     */
    fun lexicalStateAt(text: CharSequence, offset: Int): HexpatLexicalState {
        val end = offset.coerceIn(0, text.length)
        var state = HexpatLexicalState.CODE
        var i = 0
        while (i < end) {
            val c = text[i]
            when (state) {
                HexpatLexicalState.CODE -> when {
                    c == '/' && i + 1 < end && text[i + 1] == '/' -> {
                        state = HexpatLexicalState.LINE_COMMENT
                        i += 2
                    }
                    c == '/' && i + 1 < end && text[i + 1] == '*' -> {
                        state = HexpatLexicalState.BLOCK_COMMENT
                        i += 2
                    }
                    c == '"' -> {
                        state = HexpatLexicalState.STRING
                        i++
                    }
                    c == '\'' -> {
                        state = HexpatLexicalState.CHAR
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.LINE_COMMENT -> {
                    if (c == '\n') state = HexpatLexicalState.CODE
                    i++
                }
                HexpatLexicalState.BLOCK_COMMENT -> {
                    if (c == '*' && i + 1 < end && text[i + 1] == '/') {
                        state = HexpatLexicalState.CODE
                        i += 2
                    } else {
                        i++
                    }
                }
                HexpatLexicalState.STRING -> when {
                    c == '\\' -> i += 2
                    c == '"' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.CHAR -> when {
                    c == '\\' -> i += 2
                    c == '\'' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
            }
        }
        return state
    }

    fun isInComment(text: CharSequence, offset: Int): Boolean =
        lexicalStateAt(text, offset).let {
            it == HexpatLexicalState.LINE_COMMENT || it == HexpatLexicalState.BLOCK_COMMENT
        }

    fun wrapSelection(
        document: Document,
        selectionStart: Int,
        selectionEnd: Int,
        typedChar: Char,
    ): Pair<Int, Int>? {
        val wrapper = SELECTION_WRAPPERS[typedChar] ?: return null
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        if (start == end) return null
        val selected = document.charsSequence.subSequence(start, end).toString()
        document.replaceString(start, end, "${wrapper.first}$selected${wrapper.second}")
        val innerStart = start + 1
        return innerStart to (innerStart + selected.length)
    }

    fun handleBeforeCharTyped(document: Document, offset: Int, typedChar: Char): BeforeTypedResult {
        val text = document.charsSequence
        if (typedChar in SKIP_OVER_CHARS && offset < text.length && text[offset] == typedChar) {
            return BeforeTypedResult.SKIP_OVER
        }
        val closer = PAIRS[typedChar] ?: return BeforeTypedResult.CONTINUE
        if (shouldAutoPair(text, offset, typedChar, closer)) {
            document.insertString(offset, closer.toString())
        }
        return BeforeTypedResult.CONTINUE
    }

    private fun shouldAutoPair(
        text: CharSequence,
        offset: Int,
        typedChar: Char,
        closer: Char,
    ): Boolean {
        if (lexicalStateAt(text, offset) != HexpatLexicalState.CODE) return false
        if (offset >= text.length) return true
        val next = text[offset]
        if (next.isWhitespace()) return true
        if (next == closer) return true
        return next in ",;)]}"
    }

    /**
     * Completes doc comment openers (slash-star-star and slash-star-bang)
     * with the closing delimiter after the typed opener, keeping the caret
     * inside the comment. The slash-star-star form visually ends in two
     * asterisks and a slash, and slash-star-bang ends in star and slash.
     */
    fun maybeInsertDocCommentCloser(document: Document, caretOffset: Int): Boolean {
        val text = document.charsSequence
        if (caretOffset < 3) return false
        val opener = text.subSequence(caretOffset - 3, caretOffset).toString()
        if (opener != "/**" && opener != "/*!") return false
        val openerStart = caretOffset - 3
        if (openerStart > 0 && text[openerStart - 1] == '/') return false
        if (lexicalStateAt(text, openerStart) != HexpatLexicalState.CODE) return false

        // Do not add another closer if this doc comment was already closed
        // (or if the caret is right before an existing closing delimiter).
        if (caretOffset + 1 < text.length &&
            text[caretOffset] == '*' &&
            text[caretOffset + 1] == '/'
        ) {
            return false
        }
        var i = caretOffset
        val lineEnd = findLineEnd(text, caretOffset)
        while (i + 1 < lineEnd) {
            if (text[i] == '*' && text[i + 1] == '/') return false
            i++
        }
        document.insertString(caretOffset, "*/")
        return true
    }

    /**
     * Returns the offset where Smart Enter / Complete Current Statement
     * should insert a missing semicolon, or `null` when the current line does
     * not need one. Only operates in code (not comments or literals).
     */
    fun findSemicolonInsertion(text: CharSequence, caretOffset: Int): Int? {
        if (caretOffset !in 0..text.length) return null
        val lineStart = findLineStart(text, caretOffset)
        val lineEnd = findLineEnd(text, caretOffset)
        if (lexicalStateAt(text, lineStart) != HexpatLexicalState.CODE) return null
        val codeEnd = lineCodeEnd(text, lineStart, lineEnd) ?: return null
        var end = codeEnd
        while (end > lineStart && text[end - 1].isWhitespace()) end--
        if (end == lineStart) return null
        val last = text[end - 1]
        if (last == ';') return null

        if (last == '}') {
            return if (isDeclarationClosingBrace(text, end - 1)) end else null
        }
        if (last in INCOMPLETE_LINE_ENDINGS) return null

        val content = text.subSequence(lineStart, end).toString()
        if (content.startsWith("#")) return null
        val firstWord = firstCodeWord(text, lineStart, end)
        if (firstWord in NON_SEMICOLON_LINE_START) return null
        return end
    }

    /**
     * Whether [closeBraceIndex] points at a `}` that closes a hexpat
     * declaration whose grammar requires a trailing semicolon
     * (`struct`, `union`, `enum`, `bitfield`, `fn`).
     */
    fun isDeclarationClosingBrace(text: CharSequence, closeBraceIndex: Int): Boolean {
        if (closeBraceIndex !in text.indices || text[closeBraceIndex] != '}') return false
        if (lexicalStateAt(text, closeBraceIndex) != HexpatLexicalState.CODE) return false
        val open = findMatchingOpenBrace(text, closeBraceIndex) ?: return false
        val keyword = leadingKeywordBeforeBrace(text, open) ?: return false
        return keyword in DECLARATION_KEYWORDS
    }

    private fun findLineStart(text: CharSequence, offset: Int): Int {
        var i = offset.coerceAtMost(text.length)
        while (i > 0 && text[i - 1] != '\n') i--
        return i
    }

    private fun findLineEnd(text: CharSequence, offset: Int): Int {
        var i = offset.coerceAtMost(text.length)
        while (i < text.length && text[i] != '\n') i++
        return i
    }

    /**
     * End of code on the line, excluding a trailing line or block comment.
     * Returns `null` when the line ends inside a comment or literal.
     */
    private fun lineCodeEnd(text: CharSequence, lineStart: Int, lineEnd: Int): Int? {
        var state = HexpatLexicalState.CODE
        var i = lineStart
        var trailingCommentStart: Int? = null
        while (i < lineEnd) {
            val c = text[i]
            when (state) {
                HexpatLexicalState.CODE -> when {
                    c == '/' && i + 1 < lineEnd && text[i + 1] == '/' -> {
                        return trailingCommentStart ?: i
                    }
                    c == '/' && i + 1 < lineEnd && text[i + 1] == '*' -> {
                        val close = findBlockCommentEnd(text, i + 2, lineEnd)
                        if (close < 0) return null
                        if (trailingCommentStart == null) trailingCommentStart = i
                        i = close + 2
                    }
                    c == '"' -> {
                        if (!c.isWhitespace()) trailingCommentStart = null
                        state = HexpatLexicalState.STRING
                        i++
                    }
                    c == '\'' -> {
                        if (!c.isWhitespace()) trailingCommentStart = null
                        state = HexpatLexicalState.CHAR
                        i++
                    }
                    else -> {
                        if (!c.isWhitespace()) trailingCommentStart = null
                        i++
                    }
                }
                HexpatLexicalState.STRING -> when {
                    c == '\\' -> i += 2
                    c == '"' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.CHAR -> when {
                    c == '\\' -> i += 2
                    c == '\'' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
                else -> i++
            }
        }
        if (state != HexpatLexicalState.CODE) return null
        return trailingCommentStart ?: lineEnd
    }

    private fun findBlockCommentEnd(text: CharSequence, start: Int, end: Int): Int {
        var i = start
        while (i + 1 < end) {
            if (text[i] == '*' && text[i + 1] == '/') return i
            i++
        }
        return -1
    }

    private fun findMatchingOpenBrace(text: CharSequence, closeIndex: Int): Int? {
        val stack = ArrayDeque<Int>()
        var state = HexpatLexicalState.CODE
        var i = 0
        while (i <= closeIndex && i < text.length) {
            val c = text[i]
            when (state) {
                HexpatLexicalState.CODE -> when {
                    c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                        state = HexpatLexicalState.LINE_COMMENT
                        i += 2
                    }
                    c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                        state = HexpatLexicalState.BLOCK_COMMENT
                        i += 2
                    }
                    c == '"' -> {
                        state = HexpatLexicalState.STRING
                        i++
                    }
                    c == '\'' -> {
                        state = HexpatLexicalState.CHAR
                        i++
                    }
                    c == '{' -> {
                        stack.addLast(i)
                        i++
                    }
                    c == '}' -> {
                        if (stack.isEmpty()) return null
                        val open = stack.removeLast()
                        if (i == closeIndex) return open
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.LINE_COMMENT -> {
                    if (c == '\n') state = HexpatLexicalState.CODE
                    i++
                }
                HexpatLexicalState.BLOCK_COMMENT -> {
                    if (c == '*' && i + 1 < text.length && text[i + 1] == '/') {
                        state = HexpatLexicalState.CODE
                        i += 2
                    } else {
                        i++
                    }
                }
                HexpatLexicalState.STRING -> when {
                    c == '\\' -> i += 2
                    c == '"' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.CHAR -> when {
                    c == '\\' -> i += 2
                    c == '\'' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
            }
        }
        return null
    }

    private fun leadingKeywordBeforeBrace(text: CharSequence, braceIndex: Int): String? {
        var state = HexpatLexicalState.CODE
        var statementStart = 0
        var i = 0
        while (i < braceIndex) {
            val c = text[i]
            when (state) {
                HexpatLexicalState.CODE -> when {
                    c == '/' && i + 1 < braceIndex && text[i + 1] == '/' -> {
                        state = HexpatLexicalState.LINE_COMMENT
                        i += 2
                    }
                    c == '/' && i + 1 < braceIndex && text[i + 1] == '*' -> {
                        state = HexpatLexicalState.BLOCK_COMMENT
                        i += 2
                    }
                    c == '"' -> {
                        state = HexpatLexicalState.STRING
                        i++
                    }
                    c == '\'' -> {
                        state = HexpatLexicalState.CHAR
                        i++
                    }
                    c == ';' || c == '{' || c == '}' -> {
                        statementStart = i + 1
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.LINE_COMMENT -> {
                    if (c == '\n') state = HexpatLexicalState.CODE
                    i++
                }
                HexpatLexicalState.BLOCK_COMMENT -> {
                    if (c == '*' && i + 1 < braceIndex && text[i + 1] == '/') {
                        state = HexpatLexicalState.CODE
                        i += 2
                    } else {
                        i++
                    }
                }
                HexpatLexicalState.STRING -> when {
                    c == '\\' -> i += 2
                    c == '"' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.CHAR -> when {
                    c == '\\' -> i += 2
                    c == '\'' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
            }
        }
        return firstCodeWord(text, statementStart, braceIndex)
    }

    private fun firstCodeWord(text: CharSequence, start: Int, end: Int): String? {
        var state = HexpatLexicalState.CODE
        var i = start
        while (i < end) {
            val c = text[i]
            when (state) {
                HexpatLexicalState.CODE -> when {
                    c == '/' && i + 1 < end && text[i + 1] == '/' -> {
                        state = HexpatLexicalState.LINE_COMMENT
                        i += 2
                    }
                    c == '/' && i + 1 < end && text[i + 1] == '*' -> {
                        state = HexpatLexicalState.BLOCK_COMMENT
                        i += 2
                    }
                    c == '"' -> {
                        state = HexpatLexicalState.STRING
                        i++
                    }
                    c == '\'' -> {
                        state = HexpatLexicalState.CHAR
                        i++
                    }
                    c == '_' || c.isLetter() -> {
                        val wordStart = i
                        i++
                        while (i < end && (text[i] == '_' || text[i].isLetterOrDigit())) i++
                        return text.subSequence(wordStart, i).toString()
                    }
                    else -> i++
                }
                HexpatLexicalState.LINE_COMMENT -> {
                    if (c == '\n') state = HexpatLexicalState.CODE
                    i++
                }
                HexpatLexicalState.BLOCK_COMMENT -> {
                    if (c == '*' && i + 1 < end && text[i + 1] == '/') {
                        state = HexpatLexicalState.CODE
                        i += 2
                    } else {
                        i++
                    }
                }
                HexpatLexicalState.STRING -> when {
                    c == '\\' -> i += 2
                    c == '"' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
                HexpatLexicalState.CHAR -> when {
                    c == '\\' -> i += 2
                    c == '\'' || c == '\n' -> {
                        state = HexpatLexicalState.CODE
                        i++
                    }
                    else -> i++
                }
            }
        }
        return null
    }
}
