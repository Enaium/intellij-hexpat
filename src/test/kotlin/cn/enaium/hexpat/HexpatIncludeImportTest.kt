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

import cn.enaium.hexpat.psi.HexpatImportDeclaration
import cn.enaium.hexpat.psi.HexpatIncludeDirective
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatPsiFile
import cn.enaium.hexpat.psi.HexpatStringLiteral
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatFileResolver
import cn.enaium.hexpat.resolve.HexpatFileReference
import cn.enaium.treesitter.psi.Trees
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatIncludeImportTest {
    private fun files(mainSource: String): Map<String, HexpatPsiFile> =
        HexpatTestFixture.createFileTree(
            mapOf(
                "main.hexpat" to mainSource,
                "local.hexpat" to """
                    #include "nested.hexpat"
                    u32 localValue = 1;
                    fn helper(u32 v) {
                        return v + nestedValue;
                    };
                """.trimIndent(),
                "nested.hexpat" to "u32 nestedValue = 2;",
                "lib/core.pat" to "u8 coreValue;",
                "std/mem.hexpat" to """
                    namespace auto std::mem {
                        fn align(u32 value, u32 alignment) {
                            return value;
                        };
                    };
                """.trimIndent(),
                "std/ctype.hexpat" to """
                    namespace auto std::ctype {
                        fn isdigit(u8 value) {
                            return value >= 0;
                        };
                    };
                """.trimIndent(),
                "pe.hexpat" to "u8 mz;",
                "tools/match.pat" to "u8 matchValue;",
            ),
        )

    private val referenceSource = """
        #include "local.hexpat"
        #include <lib/core.pat>
        import std.mem;
        import std.ctype as c;
        import * from pe as Executable;
        import "tools/match.pat";
    """.trimIndent()

    @Test
    fun `parses include directives and import declarations into file references`() {
        val tree = files(referenceSource)
        val main = tree.getValue("main.hexpat")

        val includes = Trees.getDescendants(main).filterIsInstance<HexpatIncludeDirective>()
        assertEquals(2, includes.size)
        val quotedInclude = includes.single { it.text.contains("local.hexpat") }
        val quotedRef = quotedInclude.reference
        assertNotNull(quotedRef)
        assertSame(tree.getValue("local.hexpat"), quotedRef!!.resolve())
        assertTrue(quotedRef.isSoft)
        assertEquals(
            "local.hexpat",
            quotedInclude.text.substring(quotedRef.rangeInElement.startOffset, quotedRef.rangeInElement.endOffset),
        )

        val angleInclude = includes.single { it.text.contains("core.pat") }
        assertSame(tree.getValue("lib/core.pat"), angleInclude.reference?.resolve())

        val imports = Trees.getDescendants(main).filterIsInstance<HexpatImportDeclaration>()
        assertEquals(4, imports.size)
        val importInfos = imports.mapNotNull { HexpatFileResolver.parseImport(it) }
        assertEquals(4, importInfos.size)

        val stdMemImport = importInfos.single { it.path == "std.mem" }
        assertEquals(listOf("std", "mem"), stdMemImport.pathSegments)
        assertNull(stdMemImport.alias)
        assertTrue(!stdMemImport.wildcard)
        assertTrue(!stdMemImport.pathIsString)

        val stdCtypeImport = importInfos.single { it.path == "std.ctype" }
        assertEquals("c", stdCtypeImport.alias)

        val peImport = importInfos.single { it.path == "pe" }
        assertTrue(peImport.wildcard)
        assertEquals("Executable", peImport.alias)

        val stringImport = importInfos.single { it.path == "tools/match.pat" }
        assertTrue(stringImport.pathIsString)
        assertNull(stringImport.alias)

        val stdMemFile = tree.getValue("std/mem.hexpat")
        val stdCtypeFile = tree.getValue("std/ctype.hexpat")
        val peFile = tree.getValue("pe.hexpat")
        val matchFile = tree.getValue("tools/match.pat")

        val identifiers = main.allIdentifiers()
        val importIdentifiers = identifiers.filter { it.parent?.hexpatNodeType() == "import_declaration" }
        for (identifier in importIdentifiers) {
            assertNotNull(identifier.reference, "missing reference on import identifier '${identifier.text}'")
            assertTrue(identifier.reference is HexpatFileReference)
        }

        val stdSegments = importIdentifiers.filter { it.text == "std" }
        assertEquals(2, stdSegments.size)
        assertEquals(
            setOf(stdMemFile, stdCtypeFile),
            stdSegments.mapNotNull { it.reference?.resolve() }.toSet(),
        )
        assertSame(stdMemFile, importIdentifiers.single { it.text == "mem" }.reference?.resolve())
        assertSame(stdCtypeFile, importIdentifiers.single { it.text == "ctype" }.reference?.resolve())
        assertSame(stdCtypeFile, importIdentifiers.single { it.text == "c" }.reference?.resolve())
        assertSame(peFile, importIdentifiers.single { it.text == "pe" }.reference?.resolve())
        assertSame(peFile, importIdentifiers.single { it.text == "Executable" }.reference?.resolve())

        val stringLiteral = Trees.getDescendants(main).filterIsInstance<HexpatStringLiteral>().single()
        assertEquals("\"tools/match.pat\"", stringLiteral.text)
        assertSame(matchFile, stringLiteral.reference?.resolve())
        assertEquals(1, stringLiteral.reference?.rangeInElement?.startOffset)
        assertEquals(stringLiteral.textLength - 1, stringLiteral.reference?.rangeInElement?.endOffset)

        val direct = HexpatFileResolver.directImportedFiles(main)
        assertTrue(direct.containsAll(listOf(tree.getValue("local.hexpat"), tree.getValue("lib/core.pat"), stdMemFile, stdCtypeFile, peFile, matchFile)))
        val transitive = HexpatFileResolver.importedFiles(main)
        assertTrue(tree.getValue("nested.hexpat") in transitive)
    }

    @Test
    fun `resolves symbols through includes imports aliases and wildcard imports`() {
        val tree = files(
            """
                #include "local.hexpat"
                import std.mem;
                import std.ctype as c;
                import * from pe as Executable;

                fn run(u32 value) {
                    u32 a = helper(value);
                    u32 b = std::mem::align(value, 4);
                    bool d = c::isdigit(value);
                    Executable pattern @ 0x00;
                    u32 n = nestedValue;
                    u32 g = localValue;
                    return a + b + n + g;
                };
            """.trimIndent(),
        )
        val main = tree.getValue("main.hexpat")
        val local = tree.getValue("local.hexpat")
        val nested = tree.getValue("nested.hexpat")
        val stdMem = tree.getValue("std/mem.hexpat")
        val stdCtype = tree.getValue("std/ctype.hexpat")
        val pe = tree.getValue("pe.hexpat")

        val helperDeclaration = local.declarations("helper").single()
        val helperUsage = main.allIdentifiers("helper").single()
        assertSame(helperDeclaration, helperUsage.reference?.resolve())

        val localValueDeclaration = local.declarations("localValue").single()
        assertSame(localValueDeclaration, main.allIdentifiers("localValue").single().reference?.resolve())

        val nestedValueDeclaration = nested.declarations("nestedValue").single()
        assertSame(nestedValueDeclaration, main.allIdentifiers("nestedValue").single().reference?.resolve())

        val alignDeclaration = stdMem.declarations("align").single()
        val alignUsage = main.allIdentifiers("align").single()
        assertSame(alignDeclaration, alignUsage.reference?.resolve())

        val stdSegment = main.allIdentifiers("std").single { it.parent?.hexpatNodeType() == "qualified_identifier" }
        val memSegment = main.allIdentifiers("mem").single { it.parent?.hexpatNodeType() == "qualified_identifier" }
        assertSame(stdMem, stdSegment.reference?.resolve())
        assertSame(stdMem, memSegment.reference?.resolve())

        val isdigitDeclaration = stdCtype.declarations("isdigit").single()
        val cSegment = main.allIdentifiers("c").single { it.parent?.hexpatNodeType() == "qualified_identifier" }
        assertSame(stdCtype, cSegment.reference?.resolve())
        assertSame(isdigitDeclaration, main.allIdentifiers("isdigit").single().reference?.resolve())

        val executableUsage = main.allIdentifiers("Executable").single { it.parent?.hexpatNodeType() != "import_declaration" }
        assertSame(pe, executableUsage.reference?.resolve())
    }

    @Test
    fun `renames declarations across included and imported files`() {
        val tree = files(
            """
                #include "local.hexpat"
                import std.mem;
                fn run(u32 value) {
                    u32 a = helper(value);
                    u32 b = std::mem::align(value, 4);
                    return a + b;
                };
            """.trimIndent(),
        )
        val main = tree.getValue("main.hexpat")
        val local = tree.getValue("local.hexpat")
        val stdMem = tree.getValue("std/mem.hexpat")

        val helperDeclaration = local.declarations("helper").single()
        val helperUsage = main.allIdentifiers("helper").single()
        assertSame(helperDeclaration, helperUsage.reference?.resolve())
        helperDeclaration.setName("assist")
        helperUsage.reference?.handleElementRename("assist")
        assertEquals("assist", helperDeclaration.name)
        assertTrue(local.allIdentifiers("helper").isEmpty())
        assertTrue(main.allIdentifiers("helper").isEmpty())
        val renamedUsage = main.allIdentifiers("assist").single()
        assertSame(helperDeclaration, renamedUsage.reference?.resolve())

        val alignDeclaration = stdMem.declarations("align").single()
        val alignUsage = main.allIdentifiers("align").single()
        assertSame(alignDeclaration, alignUsage.reference?.resolve())
        alignDeclaration.setName("alignTo")
        alignUsage.reference?.handleElementRename("alignTo")
        assertEquals("alignTo", alignDeclaration.name)
        val renamedAlignUsage = main.allIdentifiers("alignTo").single()
        assertSame(alignDeclaration, renamedAlignUsage.reference?.resolve())
    }

    @Test
    fun `unresolved include and import references are soft`() {
        val main = parseHexpat(
            """
                #include "does/not/exist.hexpat"
                import missing.module;
            """.trimIndent(),
        )
        val include = Trees.getDescendants(main).filterIsInstance<HexpatIncludeDirective>().single()
        assertNotNull(include.reference)
        assertTrue(include.reference!!.isSoft)
        assertNull(include.reference?.resolve())

        val importIdentifier = main.allIdentifiers("missing").single()
        val reference = importIdentifier.reference
        assertNotNull(reference)
        assertTrue(reference!!.isSoft)
        assertNull(reference.resolve())
    }

    @Test
    fun `export visibility filters local and member declarations`() {
        val file = parseHexpat(
            """
                struct Header {
                    u32 magic;
                };
                fn helper(u32 parameter) {
                    u32 local = parameter;
                    return local;
                };
                enum Kind : u8 {
                    One,
                };
            """.trimIndent(),
        )
        val header = file.declarations("Header").single()
        val magic = file.declarations("magic").single()
        val helper = file.declarations("helper").single()
        val parameter = file.declarations("parameter").single()
        val local = file.declarations("local").single()
        val kind = file.declarations("Kind").single()
        val one = file.declarations("One").single()

        assertTrue(cn.enaium.hexpat.resolve.HexpatSymbols.isVisibleExport(header))
        assertTrue(cn.enaium.hexpat.resolve.HexpatSymbols.isVisibleExport(helper))
        assertTrue(cn.enaium.hexpat.resolve.HexpatSymbols.isVisibleExport(kind))
        assertTrue(!cn.enaium.hexpat.resolve.HexpatSymbols.isVisibleExport(magic))
        assertTrue(!cn.enaium.hexpat.resolve.HexpatSymbols.isVisibleExport(parameter))
        assertTrue(!cn.enaium.hexpat.resolve.HexpatSymbols.isVisibleExport(local))
        assertTrue(!cn.enaium.hexpat.resolve.HexpatSymbols.isVisibleExport(one))
    }
}
