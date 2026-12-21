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

import cn.enaium.hexpat.lang.HexpatCommenter
import cn.enaium.hexpat.lang.HexpatFindUsagesProvider
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import com.intellij.lang.cacheBuilder.WordOccurrence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatRenameTest {
    private val source = """
        enum Opcode : u8 {
            Nop,
            Load,
        };

        struct Header<T> {
            u32 magic;
            T payload;
        };

        fn process(u32 input) {
            Header<u32> header @ 0x00;
            u32 local = input + 1;
            Opcode op = Opcode::Nop;
            if (local > 0) {
                u32 local = 2;
                local = local + input;
            }
            return local;
        };

        u32 global = process(1);
    """.trimIndent()

    private fun renameDeclaration(file: com.intellij.psi.PsiElement, declaration: HexpatNamedPsiNode, newName: String) {
        val references = file.referencingIdentifiers(declaration)
        declaration.setName(newName)
        for (identifier in references) {
            val reference = identifier.reference
            assertNotNull(reference)
            reference!!.handleElementRename(newName)
        }
    }

    @Test
    fun `renames function declaration and usages`() {
        val file = parseHexpat(source)
        val process = file.declarations("process").single()
        val references = file.referencingIdentifiers(process)
        assertEquals(1, references.size)

        renameDeclaration(file, process, "run")

        assertEquals("run", process.name)
        assertTrue(file.text.contains("fn run(u32 input)"))
        assertTrue(file.text.contains("u32 global = run(1);"))
        assertTrue(file.allIdentifiers("process").isEmpty())

        val runUsage = file.allIdentifiers("run").single { it.parent?.hexpatNodeType() != "function_declaration" }
        assertSame(process, runUsage.reference?.resolve())
    }

    @Test
    fun `file findReferenceAt resolves usages for navigation`() {
        val file = parseHexpat(source)
        val process = file.declarations("process").single()
        val usage = file.allIdentifiers("process").single { it.reference != null }

        val reference = file.findReferenceAt(usage.textRange.startOffset)
        assertNotNull(reference)
        assertSame(process, reference!!.resolve())
        assertEquals(process.nameIdentifier?.textOffset, process.textOffset)

        val element = file.findElementAt(usage.textRange.startOffset)
        assertTrue(element != null && element.text == "process")
    }

    @Test
    fun `renames shadowed local only in its scope`() {
        val file = parseHexpat(source)
        val locals = file.declarations("local")
        assertEquals(2, locals.size)
        val outer = locals.minBy { it.textOffset }
        val inner = locals.maxBy { it.textOffset }

        renameDeclaration(file, outer, "outerValue")

        assertEquals("outerValue", outer.name)
        assertEquals("local", inner.name)
        assertTrue(file.text.contains("u32 outerValue = input + 1;"))
        assertTrue(file.text.contains("if (outerValue > 0)"))
        assertTrue(file.text.contains("return outerValue;"))
        assertTrue(file.text.contains("u32 local = 2;"))
        assertTrue(file.text.contains("local = local + input;"))

        val outerUsages = file.allIdentifiers("outerValue").filter { it.parent?.hexpatNodeType() != "variable_declarator" }
        assertEquals(2, outerUsages.size)
        assertTrue(outerUsages.all { it.reference?.resolve() == outer })
    }

    @Test
    fun `renames field and enum entry`() {
        val file = parseHexpat(source)

        val magic = file.declarations("magic").single()
        renameDeclaration(file, magic, "power")
        assertEquals("power", magic.name)
        assertTrue(file.text.contains("u32 power;"))

        val structHeader = file.declarations("Header").single()
        renameDeclaration(file, structHeader, "Packet")
        assertEquals("Packet", structHeader.name)
        assertTrue(file.text.contains("Packet<u32> header"))
        val packetUsage = file.allIdentifiers("Packet")
            .single { it.parent?.hexpatNodeType() != "struct_declaration" }
        assertEquals(structHeader, packetUsage.reference?.resolve())

        val nop = file.declarations("Nop").single()
        renameDeclaration(file, nop, "Noop")
        assertEquals("Noop", nop.name)
        assertTrue(file.text.contains("Opcode::Noop"))
        val nopUsage = file.allIdentifiers("Noop").single { it.parent?.hexpatNodeType() == "qualified_identifier" }
        assertSame(nop, nopUsage.reference?.resolve())
    }

    @Test
    fun `find usages word scanner exposes identifiers`() {
        val scanner = HexpatFindUsagesProvider().wordsScanner
        val words = ArrayList<String>()
        scanner.processWords(source) { occurrence: WordOccurrence ->
            words.add(occurrence.baseText.substring(occurrence.start, occurrence.end))
            true
        }
        assertTrue(words.contains("process"))
        assertTrue(words.contains("Header"))
        assertTrue(words.contains("magic"))
        assertTrue(words.contains("Nop"))
        assertTrue(words.contains("local"))
        assertTrue(!words.contains("enum"))
        assertTrue(!words.contains("u8"))
    }

    @Test
    fun `find usages provider describes declarations`() {
        val file = parseHexpat(source)
        val provider = HexpatFindUsagesProvider()
        val process = file.declarations("process").single()
        val magic = file.declarations("magic").single()
        assertTrue(provider.canFindUsagesFor(process))
        assertTrue(provider.canFindUsagesFor(magic))
        assertEquals("function", provider.getType(process))
        assertEquals("variable", provider.getType(magic))
        assertEquals("process", provider.getDescriptiveName(process))
        assertEquals("process", provider.getNodeText(process, true))
    }

    @Test
    fun `commenter exposes hexpat comment syntax`() {
        val commenter = HexpatCommenter()
        assertEquals("//", commenter.lineCommentPrefix)
        assertEquals("/*", commenter.blockCommentPrefix)
        assertEquals("*/", commenter.blockCommentSuffix)
    }
}
