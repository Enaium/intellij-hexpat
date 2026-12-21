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

/**
 * Computes indentation for a newly inserted line. Shared by the Enter handler
 * and unit tests so behavior does not depend on a Swing editor.
 */
internal object HexpatIndentation {
    data class Result(
        val indent: String,
        val contentPrefix: String = "",
    ) {
        val fullPrefix: String get() = indent + contentPrefix
    }

    fun indentSize(settingsIndentSize: Int?): Int =
        settingsIndentSize?.takeIf { it > 0 } ?: 4

    fun forNewLine(
        document: Document,
        caretOffset: Int,
        indentSize: Int = 4,
    ): Result? {
        val text = document.charsSequence
        if (caretOffset !in 0..text.length) return null
        val lineStart = lineStart(text, caretOffset)
        val lineEnd = lineEnd(text, caretOffset)
        val currentPrefix = text.subSequence(lineStart, caretOffset).toString()
        if (currentPrefix.any { !it.isWhitespace() }) return null

        var previousLineEnd = lineStart
        if (previousLineEnd > 0 && text[previousLineEnd - 1] == '\n') previousLineEnd--
        if (previousLineEnd > 0 && text[previousLineEnd - 1] == '\r') previousLineEnd--
        if (previousLineEnd <= 0) return Result("")
        val previousStart = lineStart(text, previousLineEnd)
        val previousLine = text.subSequence(previousStart, previousLineEnd).toString()
        if (previousLine.isBlank()) return Result("")

        val previousIndent = leadingWhitespace(previousLine)
        val trimmedPrevious = previousLine.trim()
        val stateBeforeCaret = HexpatEditing.lexicalStateAt(text, caretOffset)

        if (stateBeforeCaret == HexpatLexicalState.BLOCK_COMMENT &&
            (trimmedPrevious.startsWith("/**") ||
                trimmedPrevious.startsWith("/*!") ||
                trimmedPrevious.startsWith("*"))
        ) {
            val prefix = if (trimmedPrevious.startsWith("/**") || trimmedPrevious.startsWith("/*!")) {
                " * "
            } else {
                "* "
            }
            return Result(previousIndent, prefix)
        }

        val currentLine = text.subSequence(caretOffset, lineEnd).toString().trimStart()
        val code = stripComments(trimmedPrevious)
        val opensBlock = code.endsWith("{") || code.endsWith("(") || code.endsWith("[")
        var depth = 0
        if (opensBlock) depth++
        val closesLine = currentLine.startsWith("}") || currentLine.startsWith(")") || currentLine.startsWith("]")
        if (closesLine && depth > 0) depth--
        if (closesLine && !opensBlock && previousIndent.isNotEmpty()) {
            // Closing delimiter on a new line aligns with the corresponding opener.
            val currentIndentWidth = previousIndent.replace("\t", " ".repeat(indentSize)).length
            val reduced = (currentIndentWidth - indentSize).coerceAtLeast(0)
            return Result(" ".repeat(reduced))
        }
        if (depth > 0) {
            return Result(previousIndent + " ".repeat(indentSize))
        }
        return Result(previousIndent)
    }

    private fun stripComments(line: String): String {
        val index = line.indexOf("//")
        return (if (index >= 0) line.substring(0, index) else line).trimEnd()
    }

    private fun leadingWhitespace(line: String): String {
        val end = line.indexOfFirst { !it.isWhitespace() }
        return if (end < 0) line else line.substring(0, end)
    }

    private fun lineStart(text: CharSequence, offset: Int): Int {
        var i = offset.coerceAtMost(text.length)
        while (i > 0 && text[i - 1] != '\n') i--
        return i
    }

    private fun lineEnd(text: CharSequence, offset: Int): Int {
        var i = offset.coerceAtMost(text.length)
        while (i < text.length && text[i] != '\n') i++
        return i
    }
}
