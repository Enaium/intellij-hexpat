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
import cn.enaium.hexpat.psi.HexpatImportDeclaration
import cn.enaium.hexpat.psi.HexpatIncludeDirective
import cn.enaium.hexpat.psi.HexpatPsiFile
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatFileResolver
import cn.enaium.hexpat.resolve.HexpatLibraryPaths
import cn.enaium.treesitter.psi.Trees
import com.intellij.psi.PsiFile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatInternalLibraryTest {
    private val librarySources = mapOf(
        "std/mem.pat" to """
            #pragma once
            namespace auto std::mem {
                using Section = u128;
                enum Endian : u8 {
                    Native = 0,
                    Big = 1,
                    Little = 2,
                };
                fn align_to(u128 alignment, u128 value) {
                    return value;
                };
            };
        """.trimIndent(),
        "std/io.pat" to """
            #pragma once
            namespace auto std {
                fn print(auto fmt, auto ... args) {
                    return 0;
                };
                fn format(auto fmt, auto ... args) {
                    return fmt;
                };
            };
        """.trimIndent(),
        "std/ctype.pat" to """
            #pragma once
            namespace auto std::ctype {
                fn isdigit(char c) {
                    return c >= '0' && c <= '9';
                };
            };
        """.trimIndent(),
        "std/math.pat" to """
            #pragma once
            namespace auto std::math {
                fn max(auto a, auto b) {
                    return a;
                };
            };
        """.trimIndent(),
        "type/base.pat" to """
            #pragma once
            import std.io;
            import std.math;
            namespace auto type {
                using Hex<T> = T;
                using Oct<T> = T;
            };
        """.trimIndent(),
        "hex/impl/imhex_check.pat" to "#pragma once\n",
        "hex/core.pat" to """
            #pragma once
            import hex.impl.imhex_check;
            namespace auto hex::core {
                struct Selection {
                    bool valid;
                    u64 address, size;
                };
                fn get_selection() {
                    Selection result;
                    return result;
                };
            };
        """.trimIndent(),
        "hex/dec.pat" to """
            #pragma once
            namespace auto hex::dec {
                fn demangle(str mangled_name) {
                    return mangled_name;
                };
            };
        """.trimIndent(),
    )

    private fun buildLibraryRoot(): TestVirtualFile {
        val root = TestVirtualFile("includes", directory = true)
        for ((path, source) in librarySources) {
            var directory = root
            val segments = path.split('/')
            for (segment in segments.dropLast(1)) {
                val existing = directory.findChild(segment)
                directory = existing as? TestVirtualFile ?: TestVirtualFile(segment, directory = true).also {
                    directory.addChild(it)
                }
            }
            directory.addChild(TestVirtualFile(segments.last(), directory = false, text = source))
        }
        return root
    }

    private fun <T> withInternalLibraries(block: (TestVirtualFile) -> T): T {
        HexpatTestFixture.application
        val root = buildLibraryRoot()
        HexpatLibraryPaths.testIncludeDirectories = listOf(root)
        return try {
            block(root)
        } finally {
            HexpatLibraryPaths.testIncludeDirectories = emptyList()
        }
    }

    private fun libraryFile(name: String, imported: List<PsiFile>): PsiFile =
        imported.single { it.viewProvider.virtualFile.path.endsWith(name) }

    private fun cn.enaium.hexpat.psi.HexpatPsiFile.importPathIdentifiers(): List<HexpatIdentifier> =
        allIdentifiers().filter { it.parent?.hexpatNodeType() == "import_declaration" }

    @Test
    fun `resolves std internal libraries through imports and aliases`() {
        withInternalLibraries {
            val main = parseHexpat(
                """
                    import std.mem;
                    import std.io;
                    import std.ctype as c;

                    fn run(u32 value) {
                        std::mem::Endian endian = std::mem::Endian::Native;
                        u128 aligned = std::mem::align_to(4, value);
                        std::print("{}", aligned);
                        bool digit = c::isdigit('7');
                        return aligned;
                    };
                """.trimIndent(),
            ) as HexpatPsiFile

            val imported = HexpatFileResolver.importedFiles(main)
            val stdMem = libraryFile("/std/mem.pat", imported)
            val stdIo = libraryFile("/std/io.pat", imported)
            val stdCtype = libraryFile("/std/ctype.pat", imported)
            assertEquals(3, Trees.getDescendants(main).filterIsInstance<HexpatImportDeclaration>().size)

            val importIdentifiers = main.importPathIdentifiers()
            assertTrue(importIdentifiers.isNotEmpty())
            assertTrue(importIdentifiers.all { it.reference != null })
            for (identifier in importIdentifiers) {
                val target = identifier.reference?.resolve()
                assertNotNull(target, "unresolved import identifier ${identifier.text}")
            }
            assertSame(
                stdMem,
                importIdentifiers.first { it.text == "mem" }.reference?.resolve(),
            )
            assertSame(
                stdCtype,
                importIdentifiers.first { it.text == "ctype" }.reference?.resolve(),
            )
            assertSame(
                stdCtype,
                importIdentifiers.first { it.text == "c" }.reference?.resolve(),
            )

            val endianDeclaration = stdMem.declarations("Endian").single()
            val nativeDeclaration = stdMem.declarations("Native").single()
            val alignToDeclaration = stdMem.declarations("align_to").single()
            val printDeclaration = stdIo.declarations("print").single()
            val isdigitDeclaration = stdCtype.declarations("isdigit").single()

            val endianUsages = main.allIdentifiers("Endian")
            assertEquals(2, endianUsages.size)
            assertTrue(endianUsages.all { it.reference?.resolve() == endianDeclaration })
            assertSame(nativeDeclaration, main.allIdentifiers("Native").single().reference?.resolve())
            assertSame(alignToDeclaration, main.allIdentifiers("align_to").single().reference?.resolve())
            assertSame(printDeclaration, main.allIdentifiers("print").single().reference?.resolve())
            assertSame(isdigitDeclaration, main.allIdentifiers("isdigit").single().reference?.resolve())

            val aliasUsage = main.allIdentifiers("c").single { it.parent?.hexpatNodeType() == "qualified_identifier" }
            assertSame(stdCtype, aliasUsage.reference?.resolve())

            val printNamespaceDeclaration = stdIo.declarations("std").single()
            val printNamespaceSegment = main.allIdentifiers("std")
                .single { it.parent?.text == "std::print" }
            assertSame(printNamespaceDeclaration, printNamespaceSegment.reference?.resolve())
        }
    }

    @Test
    fun `resolves type and hex internal libraries with transitive imports`() {
        withInternalLibraries {
            val main = parseHexpat(
                """
                    import type.base;
                    import hex.core;

                    fn run(hex::core::Selection selection) {
                        type::Hex<u32> hexValue;
                        hex::core::Selection current = hex::core::get_selection();
                        std::print("{}", current.size);
                        return current.valid;
                    };
                """.trimIndent(),
            ) as HexpatPsiFile

            val imported = HexpatFileResolver.importedFiles(main)
            val typeBase = libraryFile("/type/base.pat", imported)
            val hexCore = libraryFile("/hex/core.pat", imported)
            val stdIo = libraryFile("/std/io.pat", imported)
            val stdMath = libraryFile("/std/math.pat", imported)
            assertTrue(imported.any { it.viewProvider.virtualFile.path.endsWith("/hex/impl/imhex_check.pat") })

            val hexDeclaration = typeBase.declarations("Hex").single()
            val selectionDeclaration = hexCore.declarations("Selection").single()
            val getSelectionDeclaration = hexCore.declarations("get_selection").single()
            val printDeclaration = stdIo.declarations("print").single()

            val selectionUsages = main.allIdentifiers("Selection")
            assertEquals(2, selectionUsages.size)
            assertTrue(selectionUsages.all { it.reference?.resolve() == selectionDeclaration })
            assertSame(hexDeclaration, main.allIdentifiers("Hex").single().reference?.resolve())
            assertSame(getSelectionDeclaration, main.allIdentifiers("get_selection").single().reference?.resolve())
            assertSame(printDeclaration, main.allIdentifiers("print").single().reference?.resolve())

            assertTrue(HexpatFileResolver.importedFiles(typeBase).contains(stdMath))
        }
    }

    @Test
    fun `resolves internal libraries through include directives`() {
        withInternalLibraries {
            val main = parseHexpat(
                """
                    #include <std/io.pat>
                    #include "type/base.pat"
                    fn run() {
                        std::print("hello");
                        type::Hex<u32> value;
                    };
                """.trimIndent(),
            ) as HexpatPsiFile

            val includes = Trees.getDescendants(main).filterIsInstance<HexpatIncludeDirective>()
            assertEquals(2, includes.size)
            val imported = HexpatFileResolver.importedFiles(main)
            val stdIo = libraryFile("/std/io.pat", imported)
            val typeBase = libraryFile("/type/base.pat", imported)
            val stdMath = libraryFile("/std/math.pat", imported)

            assertSame(stdIo, includes.single { it.text.contains("std/io.pat") }.reference?.resolve())
            assertSame(typeBase, includes.single { it.text.contains("type/base.pat") }.reference?.resolve())
            assertSame(stdIo.declarations("print").single(), main.allIdentifiers("print").single().reference?.resolve())
            assertSame(typeBase.declarations("Hex").single(), main.allIdentifiers("Hex").single().reference?.resolve())
            assertTrue(imported.contains(stdMath))
        }
    }

    @Test
    fun `project library files take precedence over internal libraries`() {
        withInternalLibraries {
            val tree = HexpatTestFixture.createFileTree(
                mapOf(
                    "main.hexpat" to "import std.mem;\nu32 value = local_align(4);",
                    "std/mem.hexpat" to "fn local_align(u32 x) { return x; };",
                ),
            )
            val main = tree.getValue("main.hexpat")
            val imported = HexpatFileResolver.importedFiles(main)
            assertEquals(1, imported.size)
            assertTrue(imported.single().viewProvider.virtualFile.path.endsWith("/std/mem.hexpat"))
            assertSame(
                imported.single().declarations("local_align").single(),
                main.allIdentifiers("local_align").single().reference?.resolve(),
            )
        }
    }
}
