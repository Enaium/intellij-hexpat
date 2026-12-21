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

import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.hexpatNodeType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatResolutionTest {
    private val source = """
        enum Opcode : u8 {
            Nop = 0x00,
            Load = 0x10 ... 0x1F,
        };

        struct Header<T> {
            u32 magic;
            T payload;
            u32 computed = magic;
            u8 *ptr : u32;
        };

        bitfield Flags {
            active : 1;
            if (active == 1)
                u8 rest : 4;
        };

        using Alias = Header<u32>;

        namespace auto My::NS {
            fn helper(u32 x) {
                return x;
            };
        };

        fn process(u32 input, u32 count) {
            Alias header @ 0x00;
            u32 local = input + count;
            Opcode op = Opcode::Nop;
            u32 memberValue = header.magic;
            if (local > 0) {
                u32 local = 1;
                u32 nested = local + input;
                u32 result = My::NS::helper(local);
                result = result + nested;
            }
            u32 after = local;
            return after;
        };

        u32 global = process(1, 2);
    """.trimIndent()

    private fun file() = parseHexpat(source)

    @Test
    fun `parameters and function references resolve`() {
        val file = file()
        val process = file.declarations("process").single()
        assertEquals("function_declaration", process.hexpatNodeType())

        // Top-level usage of process in global initializer.
        val processUsages = file.referencingIdentifiers(process)
        assertEquals(1, processUsages.size)
        assertEquals(process, processUsages.single().reference?.resolve())

        val input = file.declarations("input").single()
        val count = file.declarations("count").single()
        assertTrue(file.referencingIdentifiers(input).isNotEmpty())
        assertTrue(file.referencingIdentifiers(count).isNotEmpty())
        assertTrue(file.referencingIdentifiers(input).all { it.text == "input" })

        val x = file.declarations("x").single()
        assertEquals(1, file.referencingIdentifiers(x).size)
    }

    @Test
    fun `lexical scopes shadow outer declarations`() {
        val file = file()
        val locals = file.declarations("local")
        assertEquals(2, locals.size)
        val outer = locals.minBy { it.textOffset }
        val inner = locals.maxBy { it.textOffset }
        assertTrue(outer.textOffset < inner.textOffset)

        val localUsages = file.allIdentifiers("local").filter { it.reference != null }
        // outer initializer (none), if condition (outer), inner initializer (inner),
        // helper argument (inner), after initializer (outer)
        val resolvedToOuter = localUsages.filter { it.reference?.resolve() == outer }
        val resolvedToInner = localUsages.filter { it.reference?.resolve() == inner }
        assertEquals(2, resolvedToOuter.size)
        assertEquals(2, resolvedToInner.size)

        // The if-block's shadowing declaration occurs before its usages.
        val innerScope = inner.parent?.parent
        assertNotNull(innerScope)
        assertTrue(resolvedToInner.all { it.textOffset > inner.textOffset })
    }

    @Test
    fun `types templates fields aliases and bitfield fields resolve`() {
        val file = file()

        val headerDecl = file.declarations("Header").single()
        val alias = file.declarations("Alias").single()
        assertSame(alias, file.allIdentifiers("Alias").single { it.parent?.hexpatNodeType() != "using_declaration" }.reference?.resolve())
        assertEquals(headerDecl, file.allIdentifiers("Header").last().reference?.resolve())

        val t = file.declarations("T").single()
        val tUsage = file.allIdentifiers("T").single { it.reference != null }
        assertSame(t, tUsage.reference?.resolve())

        val magic = file.declarations("magic").single()
        val magicUsages = file.allIdentifiers("magic").filter { it.reference != null }
        assertEquals(2, magicUsages.size) // struct initializer and member expression
        assertTrue(magicUsages.all { it.reference?.resolve() == magic })

        val ptr = file.declarations("ptr").single()
        assertEquals("ptr", ptr.name)

        val headerVariable = file.declarations("header").single()
        val headerUsage = file.allIdentifiers("header").single { it.reference != null }
        assertSame(headerVariable, headerUsage.reference?.resolve())

        val active = file.declarations("active").single()
        val activeUsage = file.allIdentifiers("active").single { it.reference != null }
        assertSame(active, activeUsage.reference?.resolve())
    }

    @Test
    fun `qualified identifiers resolve through enum and namespace members`() {
        val file = file()

        val opcode = file.declarations("Opcode").single()
        val opcodeUsage = file.allIdentifiers("Opcode")
            .filter { it.reference != null }
        assertEquals(2, opcodeUsage.size) // type reference and qualified-identifier prefix
        val resolvedOpcode = opcodeUsage.mapNotNull { it.reference?.resolve() }
        assertTrue(resolvedOpcode.all { it == opcode })

        val nop = file.declarations("Nop").single()
        val nopUsage = file.allIdentifiers("Nop").single { it.reference != null }
        assertSame(nop, nopUsage.reference?.resolve())

        val namespace = file.declarations("NS").single()
        assertEquals("namespace_declaration", namespace.hexpatNodeType())

        val helper = file.declarations("helper").single()
        val helperUsage = file.allIdentifiers("helper").single { it.reference != null }
        assertSame(helper, helperUsage.reference?.resolve())

        val mySegments = file.allIdentifiers("My").filter { it.reference != null }
        val nsSegments = file.allIdentifiers("NS").filter { it.reference != null }
        assertTrue(mySegments.isNotEmpty())
        assertTrue(nsSegments.isNotEmpty())
        assertTrue(mySegments.all { it.reference?.resolve() == namespace })
        assertTrue(nsSegments.all { it.reference?.resolve() == namespace })
    }

    @Test
    fun `identifier shapes classified for highlighting`() {
        val file = file()
        val identifiers = file.allIdentifiers()
        val declarationIds = identifiers.filter { it.reference == null }
        assertTrue(declarationIds.any { it.text == "process" })
        assertNull(identifiers.first { it.text == "process" && it.parent?.hexpatNodeType() == "function_declaration" }.reference)

        val processUsage = identifiers.single {
            it.text == "process" && it.parent?.hexpatNodeType() != "function_declaration"
        }
        assertNotNull(processUsage.reference)
        assertNotNull(processUsage.reference?.resolve())
    }
}
