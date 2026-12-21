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

package cn.enaium.hexpat

import cn.enaium.hexpat.editor.BeforeTypedResult
import cn.enaium.hexpat.editor.HexpatEditing
import com.intellij.mock.MockDocument
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatEditingTest {
    private fun document(text: String = ""): MockDocument =
        MockDocument().apply { replaceText(text, 0) }

    private fun typeOpener(document: MockDocument, offset: Int, typed: Char): Int {
        val result = HexpatEditing.handleBeforeCharTyped(document, offset, typed)
        assertEquals(BeforeTypedResult.CONTINUE, result)
        document.insertString(offset, typed.toString())
        return offset + 1
    }

    private fun typeWithDocCommentCompletion(document: MockDocument, caret: Int, text: String): Int {
        var current = caret
        for (char in text) {
            document.insertString(current, char.toString())
            current++
            HexpatEditing.maybeInsertDocCommentCloser(document, current)
        }
        return current
    }

    private fun completeStatement(source: String, caret: Int = source.length): String {
        val document = document(source)
        HexpatEditing.findSemicolonInsertion(document.charsSequence, caret)?.let {
            document.insertString(it, ";")
        }
        return document.text
    }

    @Test
    fun `auto-closes brackets and quotes and skips existing closers`() {
        HexpatTestFixture.application

        val parenthesis = document()
        val afterOpen = typeOpener(parenthesis, 0, '(')
        assertEquals("()", parenthesis.text)
        assertEquals(1, afterOpen)
        assertEquals(
            BeforeTypedResult.SKIP_OVER,
            HexpatEditing.handleBeforeCharTyped(parenthesis, 1, ')'),
        )

        val quote = document()
        typeOpener(quote, 0, '"')
        assertEquals("\"\"", quote.text)

        val charLiteral = document()
        typeOpener(charLiteral, 0, '\'')
        assertEquals("''", charLiteral.text)

        val brace = document("fn f() ")
        typeOpener(brace, brace.textLength, '{')
        assertEquals("fn f() {}", brace.text)

        val semicolon = document("u32 x = 1;")
        assertEquals(
            BeforeTypedResult.SKIP_OVER,
            HexpatEditing.handleBeforeCharTyped(semicolon, 9, ';'),
        )
    }

    @Test
    fun `does not auto-pair inside comments or literals`() {
        HexpatTestFixture.application

        val lineComment = document("// note ")
        HexpatEditing.handleBeforeCharTyped(lineComment, lineComment.textLength, '(')
        assertEquals("// note ", lineComment.text)

        val blockComment = document("/* note ")
        HexpatEditing.handleBeforeCharTyped(blockComment, blockComment.textLength, '"')
        assertEquals("/* note ", blockComment.text)

        val string = document("str value = \"abc")
        HexpatEditing.handleBeforeCharTyped(string, string.textLength, '[')
        assertEquals("str value = \"abc", string.text)
    }

    @Test
    fun `wraps selected text with typed delimiter`() {
        HexpatTestFixture.application

        val parenthesis = document("value")
        val inner = HexpatEditing.wrapSelection(parenthesis, 0, 5, '(')
        assertEquals("(value)", parenthesis.text)
        assertEquals(1 to 6, inner)

        val quote = document("hello")
        val quoteInner = HexpatEditing.wrapSelection(quote, 0, 5, '"')
        assertEquals("\"hello\"", quote.text)
        assertEquals(1 to 6, quoteInner)

        val plain = document("value")
        assertEquals(null, HexpatEditing.wrapSelection(plain, 0, 5, ';'))
        assertEquals("value", plain.text)
    }

    @Test
    fun `closes doc comments after slash-star-star and slash-star-bang`() {
        HexpatTestFixture.application

        val blockDoc = document()
        var caret = typeWithDocCommentCompletion(blockDoc, 0, "/**")
        assertEquals("/***/", blockDoc.text)
        assertEquals(3, caret)
        assertEquals(false, HexpatEditing.maybeInsertDocCommentCloser(blockDoc, caret))
        blockDoc.insertString(caret, " docs ")
        assertEquals("/** docs */", blockDoc.text)

        val fileDoc = document()
        caret = typeWithDocCommentCompletion(fileDoc, 0, "/*!")
        assertEquals("/*!*/", fileDoc.text)
        assertEquals(3, caret)
        fileDoc.insertString(caret, " file docs ")
        assertEquals("/*! file docs */", fileDoc.text)
    }

    @Test
    fun `does not add a second doc comment closer`() {
        HexpatTestFixture.application

        val alreadyClosed = document("/***/")
        assertFalse(HexpatEditing.maybeInsertDocCommentCloser(alreadyClosed, 3))
        assertEquals("/***/", alreadyClosed.text)

        val insideComment = document("/* existing ")
        val offset = insideComment.textLength
        insideComment.insertString(offset, "/**")
        assertFalse(HexpatEditing.maybeInsertDocCommentCloser(insideComment, offset + 3))

        val insideString = document("str s = \"")
        val stringOffset = insideString.textLength
        insideString.insertString(stringOffset, "/**")
        assertFalse(HexpatEditing.maybeInsertDocCommentCloser(insideString, stringOffset + 3))

        val insideLineComment = document("// ")
        val commentOffset = insideLineComment.textLength
        insideLineComment.insertString(commentOffset, "/**")
        assertFalse(HexpatEditing.maybeInsertDocCommentCloser(insideLineComment, commentOffset + 3))
    }

    @Test
    fun `smart enter adds missing semicolons`() {
        HexpatTestFixture.application

        assertEquals("u32 value = 1;", completeStatement("u32 value = 1"))
        assertEquals("return value;", completeStatement("return value"))
        assertEquals("std::print(\"value\");", completeStatement("std::print(\"value\")"))
        assertEquals("u32 value = 1; // note", completeStatement("u32 value = 1 // note"))
        assertEquals("u32 value = 1; /* note */", completeStatement("u32 value = 1 /* note */"))
        assertEquals(
            "struct Header {\n    u32 magic;\n};",
            completeStatement("struct Header {\n    u32 magic;\n}"),
        )
        assertEquals(
            "fn run(u32 value) {\n    return value;\n};",
            completeStatement("fn run(u32 value) {\n    return value;\n}"),
        )
        assertEquals(
            "struct Header {\n} [[sealed]];",
            completeStatement("struct Header {\n} [[sealed]]"),
        )

        // Already complete or not a semicolon-terminated statement.
        assertEquals("u32 value = 1;", completeStatement("u32 value = 1;"))
        assertEquals("if (value)", completeStatement("if (value)"))
        assertEquals("fn run()", completeStatement("fn run()"))
        assertEquals("#include <std/core.pat>", completeStatement("#include <std/core.pat>"))
        assertEquals("u32 value = ", completeStatement("u32 value = "))
        assertEquals("namespace demo {\n}", completeStatement("namespace demo {\n}"))
        assertEquals("if (value) {\n}", completeStatement("if (value) {\n}"))
        assertEquals("match (value) {\n}", completeStatement("match (value) {\n}"))
        assertEquals("// note", completeStatement("// note"))
        assertEquals("/* note */", completeStatement("/* note */"))
    }

    @Test
    fun `smart enter skips lines ending inside open literals`() {
        HexpatTestFixture.application

        assertTrue(HexpatEditing.findSemicolonInsertion("u32 value = \"text", 17) == null)
        assertTrue(HexpatEditing.findSemicolonInsertion("/* block", 8) == null)
        assertTrue(HexpatEditing.findSemicolonInsertion("", 0) == null)
    }
}
