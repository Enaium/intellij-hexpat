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

import cn.enaium.hexpat.highlighting.HexpatAnnotator
import cn.enaium.hexpat.highlighting.HexpatTextAttributes
import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.treesitter.psi.Trees
import com.intellij.codeInsight.daemon.impl.AnnotationHolderImpl
import com.intellij.lang.annotation.AnnotationSession
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.PsiFile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HexpatAnnotatorTest {
    private val source = """
        enum Opcode : u8 {
            Nop,
        };

        struct Header<T> {
            u32 magic;
            T payload;
        };

        Header<u8> header @ 0x10;

        fn process(u32 input) {
            u32 local = input + 1;
            Opcode op = Opcode::Nop;
            DECODERET
            return local;
        };

        u32 global = process(1);
        u32 raw @ 0x00 [[inline]];
    """.trimIndent()

    @Suppress("DEPRECATION")
    private fun annotate(file: PsiFile): AnnotationHolderImpl {
        val holder = AnnotationHolderImpl(AnnotationSession(file), false)
        val annotator = HexpatAnnotator()
        for (element in Trees.getDescendants(file)) {
            holder.runAnnotatorWithContext(element, annotator)
        }
        holder.assertAllAnnotationsCreated()
        return holder
    }

    private fun AnnotationHolderImpl.attributeAt(identifier: HexpatIdentifier): TextAttributesKey? {
        val annotation = firstOrNull {
            it.startOffset == identifier.textRange.startOffset &&
                it.endOffset == identifier.textRange.endOffset
        }
        return annotation?.textAttributes
    }

    @Test
    fun `highlights declarations and usages semantically`() {
        val file = parseHexpat(source)
        val holder = annotate(file)

        fun ids(text: String) = file.allIdentifiers(text)
        fun declarationId(text: String) = ids(text).first { it.reference == null }
        fun usageId(text: String) = ids(text).first { it.reference != null }

        assertEquals(DefaultLanguageHighlighterColors.FUNCTION_DECLARATION, holder.attributeAt(declarationId("process")))
        assertEquals(DefaultLanguageHighlighterColors.FUNCTION_CALL, holder.attributeAt(usageId("process")))
        assertEquals(HexpatTextAttributes.TYPE_DEFINITION, holder.attributeAt(declarationId("Header")))
        assertEquals(HexpatTextAttributes.TYPE_DEFINITION, holder.attributeAt(usageId("Header")))
        assertEquals(HexpatTextAttributes.TYPE_PARAMETER, holder.attributeAt(declarationId("T")))
        assertEquals(HexpatTextAttributes.TYPE_PARAMETER, holder.attributeAt(usageId("T")))
        assertEquals(DefaultLanguageHighlighterColors.INSTANCE_FIELD, holder.attributeAt(declarationId("magic")))
        assertEquals(DefaultLanguageHighlighterColors.PARAMETER, holder.attributeAt(declarationId("input")))
        assertEquals(DefaultLanguageHighlighterColors.PARAMETER, holder.attributeAt(usageId("input")))
        assertEquals(DefaultLanguageHighlighterColors.LOCAL_VARIABLE, holder.attributeAt(declarationId("local")))
        assertEquals(DefaultLanguageHighlighterColors.LOCAL_VARIABLE, holder.attributeAt(usageId("local")))
        assertEquals(DefaultLanguageHighlighterColors.GLOBAL_VARIABLE, holder.attributeAt(declarationId("global")))
        assertEquals(HexpatTextAttributes.TYPE_DEFINITION, holder.attributeAt(declarationId("Opcode")))
        assertEquals(HexpatTextAttributes.TYPE_DEFINITION, holder.attributeAt(usageId("Opcode")))
        assertEquals(DefaultLanguageHighlighterColors.CONSTANT, holder.attributeAt(declarationId("Nop")))
        assertEquals(DefaultLanguageHighlighterColors.CONSTANT, holder.attributeAt(usageId("Nop")))
        assertEquals(HexpatTextAttributes.ATTRIBUTE, holder.attributeAt(declarationId("inline")))
        assertEquals(HexpatTextAttributes.MACRO, holder.attributeAt(declarationId("DECODERET")))
    }
}
