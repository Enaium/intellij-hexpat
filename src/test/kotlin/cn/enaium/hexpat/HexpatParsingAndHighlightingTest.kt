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

import cn.enaium.hexpat.highlighting.HexpatSyntaxHighlighter
import cn.enaium.hexpat.highlighting.HexpatTextAttributes
import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.lexer.TokenIElementType
import cn.enaium.treesitter.psi.Trees
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiErrorElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatParsingAndHighlightingTest {
    private val source = """
        // header comment
        #include <std/core.pat>
        struct Header<T> {
            u32 magic;
            T payload;
        };
        fn read(ref u32 value) {
            u32 local = value + 0x10;
            return local;
        };
        Header<u32> header @ 0x00;
    """.trimIndent()

    @Test
    fun `parses hexpat into custom PSI nodes`() {
        val file = parseHexpat(source)
        assertTrue(file.collectErrors().isEmpty())

        val identifiers = file.allIdentifiers()
        assertTrue(identifiers.isNotEmpty())
        assertTrue(identifiers.all { it.references.size <= 1 })

        val header = file.declarations("Header").single()
        assertEquals("struct_declaration", header.hexpatNodeType())
        assertEquals("Header", header.nameIdentifier?.text)

        val read = file.declarations("read").single()
        assertEquals("function_declaration", read.hexpatNodeType())
        assertEquals("read", read.nameIdentifier?.text)

        val magic = file.declarations("magic").single()
        assertEquals("variable_declarator", magic.hexpatNodeType())

        val t = file.declarations("T").single()
        assertEquals("template_parameter", t.hexpatNodeType())

        val value = file.declarations("value").single()
        assertEquals("parameter", value.hexpatNodeType())

        val headerProgram = Trees.findAllNodes(file, "program").single()
        assertEquals("program", headerProgram.hexpatNodeType())

        val comment = file.rawDescendants()
            .filterIsInstance<PsiComment>()
            .single()
        assertEquals("// header comment", comment.text)
    }

    @Test
    fun `reports syntax errors as PsiErrorElement`() {
        val file = parseHexpat("struct Broken { u32 ; }; fn (")
        assertTrue(file.collectErrors().isNotEmpty())
    }

    @Test
    fun `syntax highlighter maps lexical token types`() {
        val highlighter = HexpatSyntaxHighlighter()
        val lexer = highlighter.highlightingLexer
        lexer.start(source)

        val highlights = LinkedHashMap<String, List<TextAttributesKey>>()
        while (true) {
            val tokenType = lexer.tokenType ?: break
            val nodeType = (tokenType as? TokenIElementType)?.nodeType
            if (nodeType != null) {
                highlights[nodeType] = highlighter.getTokenHighlights(tokenType).toList()
            }
            lexer.advance()
        }

        assertEquals(listOf(DefaultLanguageHighlighterColors.LINE_COMMENT), highlights["comment"])
        assertEquals(listOf(HexpatTextAttributes.PREPROCESSOR), highlights["preproc_include"])
        assertEquals(listOf(DefaultLanguageHighlighterColors.KEYWORD), highlights["struct"])
        assertEquals(listOf(DefaultLanguageHighlighterColors.KEYWORD), highlights["fn"])
        assertEquals(listOf(DefaultLanguageHighlighterColors.NUMBER), highlights["number"])
        assertEquals(listOf(DefaultLanguageHighlighterColors.OPERATION_SIGN), highlights["+"])
        assertEquals(listOf(DefaultLanguageHighlighterColors.PARENTHESES), highlights["("])
        assertEquals(listOf(DefaultLanguageHighlighterColors.BRACES), highlights["{"])
        assertEquals(listOf(DefaultLanguageHighlighterColors.IDENTIFIER), highlights["identifier"])
        assertEquals(listOf(HexpatTextAttributes.BUILTIN_TYPE), highlights["u32"])
    }

    @Test
    fun `declaration identifiers do not expose references`() {
        val file = parseHexpat(source)
        val header = file.declarations("Header").single()
        val nameIdentifier = header.nameIdentifier as HexpatIdentifier
        assertNull(nameIdentifier.reference)
        assertTrue(nameIdentifier.references.isEmpty())
        assertNotNull(header.nameIdentifier)
    }

    private fun com.intellij.psi.PsiElement.collectErrors(): List<PsiErrorElement> =
        rawDescendants().filterIsInstance<PsiErrorElement>()

    private fun com.intellij.psi.PsiElement.rawDescendants(): List<com.intellij.psi.PsiElement> {
        val result = ArrayList<com.intellij.psi.PsiElement>()
        fun visit(element: com.intellij.psi.PsiElement) {
            result.add(element)
            var child = element.firstChild
            while (child != null) {
                visit(child)
                child = child.nextSibling
            }
        }
        visit(this)
        return result
    }
}
