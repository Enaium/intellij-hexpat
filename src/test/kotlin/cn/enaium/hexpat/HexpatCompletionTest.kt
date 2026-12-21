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

import cn.enaium.hexpat.completion.HexpatCompletionConfidence
import cn.enaium.hexpat.completion.HexpatCompletionContributor
import cn.enaium.hexpat.completion.HexpatPathCompletion
import cn.enaium.hexpat.completion.HexpatWordCompletionFilter
import cn.enaium.hexpat.completion.PathCompletionKind
import cn.enaium.hexpat.editor.HexpatEditing
import cn.enaium.hexpat.psi.HexpatPsiFile
import cn.enaium.hexpat.resolve.HexpatLibraryPaths
import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.icons.AllIcons
import com.intellij.mock.MockDocument
import com.intellij.util.ThreeState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatCompletionTest {
    private fun withCaret(source: String): Pair<String, Int> {
        val marker = "<caret>"
        val offset = source.indexOf(marker)
        require(offset >= 0) { "Missing $marker" }
        return source.replace(marker, "") to offset
    }

    private fun createProject(mainSource: String): HexpatPsiFile =
        HexpatTestFixture.createFileTree(
            mapOf(
                "main.hexpat" to mainSource,
                "local.hexpat" to "u32 localValue;",
                "pe.hexpat" to "u8 mz;",
                "lib/core.pat" to "u8 coreValue;",
                "std/mem.hexpat" to "namespace auto std::mem { fn align(u32 v) { return v; }; };",
                "std/ctype.hexpat" to "namespace auto std::ctype { fn isdigit(u8 v) { return v; }; };",
                "tools/match.pat" to "u8 matchValue;",
            ),
        ).getValue("main.hexpat")

    private fun <T> withInternalLibraries(block: () -> T): T {
        HexpatTestFixture.application
        val root = TestVirtualFile("includes", directory = true)
        fun add(path: String, source: String = "") {
            var directory = root
            val parts = path.split('/')
            for (part in parts.dropLast(1)) {
                val existing = directory.children
                    .firstOrNull { it.name == part && it.isDirectory } as? TestVirtualFile
                directory = existing ?: TestVirtualFile(part, directory = true).also(directory::addChild)
            }
            directory.addChild(TestVirtualFile(parts.last(), directory = false, text = source))
        }
        add("std/io.pat", "namespace auto std::io { fn print() {}; };")
        add("hex/core.pat", "namespace auto hex::core { fn get_selection() {}; };")
        add("hex/impl/imhex_check.pat", "namespace auto hex::impl::imhex_check {};")
        add("type/base.pat", "namespace auto type::base {};")
        add("type/types/c.pat", "namespace auto type::types::c {};")
        HexpatLibraryPaths.testIncludeDirectories = listOf(root)
        try {
            return block()
        } finally {
            HexpatLibraryPaths.testIncludeDirectories = emptyList()
        }
    }

    @Test
    fun `detects include path contexts`() {
        val quoted = withCaret("#include \"lib/co<caret>\"")
        val quotedContext = HexpatPathCompletion.detect(quoted.first, quoted.second)
        checkNotNull(quotedContext)
        assertEquals(PathCompletionKind.INCLUDE_QUOTED, quotedContext.kind)
        assertEquals("lib/", quotedContext.basePath)
        assertEquals("co", quotedContext.query)

        val angle = withCaret("#include <hex/<caret>")
        val angleContext = HexpatPathCompletion.detect(angle.first, angle.second)
        checkNotNull(angleContext)
        assertEquals(PathCompletionKind.INCLUDE_ANGLE, angleContext.kind)
        assertEquals("hex/", angleContext.basePath)
        assertEquals("", angleContext.query)

        val missingDelimiter = withCaret("#include <caret>")
        val missingContext = HexpatPathCompletion.detect(missingDelimiter.first, missingDelimiter.second)
        checkNotNull(missingContext)
        assertEquals(PathCompletionKind.INCLUDE_QUOTED, missingContext.kind)
        assertEquals('"', missingContext.openingDelimiterToInsert)
        assertEquals("", missingContext.query)

        val completed = withCaret("#include \"local.hexpat\"<caret>")
        assertNull(HexpatPathCompletion.detect(completed.first, completed.second))
    }

    @Test
    fun `detects import dotted and string path contexts`() {
        val dotted = withCaret("import std.me<caret>")
        val dottedContext = HexpatPathCompletion.detect(dotted.first, dotted.second)
        checkNotNull(dottedContext)
        assertEquals(PathCompletionKind.IMPORT_DOTTED, dottedContext.kind)
        assertEquals("std.", dottedContext.basePath)
        assertEquals("me", dottedContext.query)

        val afterDot = withCaret("import std.<caret>")
        val afterDotContext = HexpatPathCompletion.detect(afterDot.first, afterDot.second)
        checkNotNull(afterDotContext)
        assertEquals("std.", afterDotContext.basePath)
        assertEquals("", afterDotContext.query)

        val wildcard = withCaret("import * from he<caret>")
        val wildcardContext = HexpatPathCompletion.detect(wildcard.first, wildcard.second)
        checkNotNull(wildcardContext)
        assertEquals(PathCompletionKind.IMPORT_DOTTED, wildcardContext.kind)
        assertEquals("he", wildcardContext.query)

        val stringPath = withCaret("import \"tools/ma<caret>\"")
        val stringContext = HexpatPathCompletion.detect(stringPath.first, stringPath.second)
        checkNotNull(stringContext)
        assertEquals(PathCompletionKind.IMPORT_STRING, stringContext.kind)
        assertEquals("tools/", stringContext.basePath)
        assertEquals("ma", stringContext.query)
    }

    @Test
    fun `does not trigger path completion outside path contexts`() {
        for (marked in listOf(
            "import std.mem as <caret>c;",
            "import std.mem; <caret>",
            "u32 std = <caret>1;",
            "fn helper() { return <caret>std; };",
            "import \"tools/match.pat\"<caret>;",
        )) {
            val (source, offset) = withCaret(marked)
            assertNull(HexpatPathCompletion.detect(source, offset), marked)
        }
    }

    @Test
    fun `suppresses completion inside block and line comments`() {
        for (marked in listOf(
            "/*\n    #include \"std/<caret>\"\n*/",
            "// #include \"std/<caret>\"",
            "/**\n * std::mem<caret>\n */",
            "/* import std.<caret> */",
        )) {
            val (source, offset) = withCaret(marked)
            assertTrue(HexpatEditing.isInComment(source, offset), marked)
            assertNull(HexpatPathCompletion.detect(source, offset), marked)
        }

        for (marked in listOf(
            "#include \"std/<caret>\"",
            "import std.<caret>",
            "fn main() { <caret> }",
            "/* comment */ <caret>",
        )) {
            val (source, offset) = withCaret(marked)
            assertFalse(HexpatEditing.isInComment(source, offset), marked)
        }
    }

    @Test
    fun `completion confidence skips comments and word completion filter disables comment token`() {
        HexpatTestFixture.application

        val blockComment = parseHexpat("/* comment */")
        val confidence = HexpatCompletionConfidence()
        assertEquals(
            ThreeState.YES,
            confidence.shouldSkipAutopopup(blockComment, blockComment, "/* co".length),
        )
        assertEquals(
            ThreeState.UNSURE,
            confidence.shouldSkipAutopopup(blockComment, blockComment, blockComment.textLength),
        )

        val commentToken = cn.enaium.hexpat.HexpatElementTypes.token("comment")
        val filter = HexpatWordCompletionFilter()
        if (commentToken != null) assertFalse(filter.isWordCompletionEnabledIn(commentToken))
        assertFalse(filter.isWordCompletionEnabledIn(cn.enaium.hexpat.HexpatElementTypes.identifier))
    }

    @Test
    fun `completes include paths from project and internal libraries`() {
        withInternalLibraries {
            val (nestedSource, nestedOffset) = withCaret("#include \"std/<caret>\"")
            val nestedFile = createProject(nestedSource)
            val nestedContext = checkNotNull(HexpatPathCompletion.detect(nestedFile.text, nestedOffset))
            val nested = HexpatPathCompletion.suggestions(nestedFile, nestedContext)
            assertTrue(nested.any { it.lookupString == "mem.hexpat" && !it.directory })
            assertTrue(nested.any { it.lookupString == "ctype.hexpat" && !it.directory })
            assertTrue(nested.any { it.lookupString == "io.pat" && !it.directory })

            val (libSource, libOffset) = withCaret("#include \"lib/co<caret>\"")
            val libFile = createProject(libSource)
            val libContext = checkNotNull(HexpatPathCompletion.detect(libFile.text, libOffset))
            val libSuggestions = HexpatPathCompletion.suggestions(libFile, libContext)
            assertTrue(libSuggestions.any { it.lookupString == "core.pat" && it.typeText == ".pat" })

            val (angleSource, angleOffset) = withCaret("#include <hex/<caret>")
            val angleFile = createProject(angleSource)
            val angleContext = checkNotNull(HexpatPathCompletion.detect(angleFile.text, angleOffset))
            val angleSuggestions = HexpatPathCompletion.suggestions(angleFile, angleContext)
            assertTrue(angleSuggestions.any { it.lookupString == "core.pat" && !it.directory })
            assertTrue(angleSuggestions.any { it.lookupString == "impl" && it.directory })

            val (rootSource, rootOffset) = withCaret("#include <caret>")
            val rootFile = createProject(rootSource)
            val rootContext = checkNotNull(HexpatPathCompletion.detect(rootFile.text, rootOffset))
            val rootSuggestions = HexpatPathCompletion.suggestions(rootFile, rootContext)
            assertTrue(rootSuggestions.any { it.lookupString == "local.hexpat" && !it.directory })
            assertTrue(rootSuggestions.any { it.lookupString == "lib" && it.directory })
            assertTrue(rootSuggestions.any { it.lookupString == "hex" && it.directory })
            assertTrue(rootSuggestions.none { it.lookupString == "main.hexpat" })

            val dir = rootSuggestions.single { it.lookupString == "lib" }
            val dirPresentation = LookupElementPresentation.renderElement(
                HexpatCompletionContributor.createPathLookup(rootContext, dir),
            )
            assertEquals("lib", dirPresentation.itemText)
            assertEquals("folder", dirPresentation.typeText)
            assertEquals("/", dirPresentation.tailText)
            assertSame(AllIcons.Nodes.Folder, dirPresentation.icon)

            val file = rootSuggestions.single { it.lookupString == "local.hexpat" }
            val filePresentation = LookupElementPresentation.renderElement(
                HexpatCompletionContributor.createPathLookup(rootContext, file),
            )
            assertEquals("local.hexpat", filePresentation.itemText)
            assertEquals(".hexpat", filePresentation.typeText)
            assertSame(HexpatIcons.FILE, filePresentation.icon)
        }
    }

    @Test
    fun `completes dotted import paths from project and internal libraries`() {
        withInternalLibraries {
            val (rootSource, rootOffset) = withCaret("import <caret>")
            val rootFile = createProject(rootSource)
            val rootContext = checkNotNull(HexpatPathCompletion.detect(rootFile.text, rootOffset))
            val rootSuggestions = HexpatPathCompletion.suggestions(rootFile, rootContext)
            assertTrue(rootSuggestions.any { it.lookupString == "hex" && it.directory })
            assertTrue(rootSuggestions.any { it.lookupString == "std" && it.directory })
            assertTrue(rootSuggestions.any { it.lookupString == "type" && it.directory })
            assertTrue(rootSuggestions.any { it.lookupString == "local" && !it.directory })
            assertTrue(rootSuggestions.any { it.lookupString == "pe" && !it.directory })
            assertTrue(rootSuggestions.none { it.lookupString == "main" })

            val (stdSource, stdOffset) = withCaret("import std.<caret>")
            val stdFile = createProject(stdSource)
            val stdContext = checkNotNull(HexpatPathCompletion.detect(stdFile.text, stdOffset))
            val stdSuggestions = HexpatPathCompletion.suggestions(stdFile, stdContext)
            assertTrue(stdSuggestions.any { it.lookupString == "mem" && !it.directory })
            assertTrue(stdSuggestions.any { it.lookupString == "ctype" && !it.directory })
            assertTrue(stdSuggestions.any { it.lookupString == "io" && !it.directory })

            val (deepSource, deepOffset) = withCaret("import hex.impl.<caret>")
            val deepFile = createProject(deepSource)
            val deepContext = checkNotNull(HexpatPathCompletion.detect(deepFile.text, deepOffset))
            val deepSuggestions = HexpatPathCompletion.suggestions(deepFile, deepContext)
            assertEquals(listOf("imhex_check"), deepSuggestions.map { it.lookupString })

            val (wildcardSource, wildcardOffset) = withCaret("import * from st<caret>")
            val wildcardFile = createProject(wildcardSource)
            val wildcardContext = checkNotNull(HexpatPathCompletion.detect(wildcardFile.text, wildcardOffset))
            val wildcardSuggestions = HexpatPathCompletion.suggestions(wildcardFile, wildcardContext)
            assertTrue(wildcardSuggestions.any { it.lookupString == "std" && it.directory })

            val stdDir = stdSuggestions.firstOrNull { it.directory }
            assertNull(stdDir)
            val rootDir = rootSuggestions.single { it.lookupString == "std" }
            val dirPresentation = LookupElementPresentation.renderElement(
                HexpatCompletionContributor.createPathLookup(rootContext, rootDir),
            )
            assertEquals("std", dirPresentation.itemText)
            assertEquals("folder", dirPresentation.typeText)
            assertEquals(".", dirPresentation.tailText)
            assertSame(AllIcons.Nodes.Folder, dirPresentation.icon)

            val module = stdSuggestions.single { it.lookupString == "mem" }
            val modulePresentation = LookupElementPresentation.renderElement(
                HexpatCompletionContributor.createPathLookup(stdContext, module),
            )
            assertEquals("mem", modulePresentation.itemText)
            assertEquals(".hexpat", modulePresentation.typeText)
            assertSame(HexpatIcons.FILE, modulePresentation.icon)
        }
    }

    @Test
    fun `completes string import paths`() {
        withInternalLibraries {
            val (source, offset) = withCaret("import \"tools/ma<caret>\"")
            val file = createProject(source)
            val context = checkNotNull(HexpatPathCompletion.detect(file.text, offset))
            val suggestions = HexpatPathCompletion.suggestions(file, context)
            assertTrue(suggestions.any { it.lookupString == "match.pat" && !it.directory })
        }
    }

    @Test
    fun `path insertion appends separators and closing delimiters once`() {
        HexpatTestFixture.application
        fun document(text: String): MockDocument = MockDocument().apply { replaceText(text, 0) }

        val directoryDocument = document("#include \"std")
        val directoryTail = HexpatCompletionContributor.insertDirectorySeparator(
            directoryDocument,
            directoryDocument.textLength,
            '/',
        )
        assertEquals("#include \"std/", directoryDocument.text)
        assertEquals(directoryDocument.textLength, directoryTail)

        val existingSeparator = document("#include \"std/foo")
        val existingTail = HexpatCompletionContributor.insertDirectorySeparator(existingSeparator, 13, '/')
        assertEquals("#include \"std/foo", existingSeparator.text)
        assertEquals(14, existingTail)

        val missingClosing = document("#include \"local.hexpat")
        val closingTail = HexpatCompletionContributor.insertClosingDelimiter(
            missingClosing,
            missingClosing.textLength,
            '"',
        )
        assertEquals("#include \"local.hexpat\"", missingClosing.text)
        assertEquals(missingClosing.textLength, closingTail)

        val existingClosing = document("#include \"local.hexpat\"")
        val existingClosingTail = HexpatCompletionContributor.insertClosingDelimiter(
            existingClosing,
            existingClosing.textLength - 1,
            '"',
        )
        assertEquals("#include \"local.hexpat\"", existingClosing.text)
        assertEquals(existingClosing.textLength, existingClosingTail)

        val laterClosing = document("#include \"local\" / other")
        val laterTail = HexpatCompletionContributor.insertClosingDelimiter(laterClosing, 13, '"')
        assertEquals("#include \"local\" / other", laterClosing.text)
        assertEquals(13, laterTail)

        val dottedImport = document("import std.mem")
        assertEquals(
            dottedImport.textLength,
            HexpatCompletionContributor.insertClosingDelimiter(dottedImport, dottedImport.textLength, null),
        )
        assertEquals("import std.mem", dottedImport.text)
    }

    @Test
    fun `completion classifies built-in types as types instead of words`() {
        for (type in listOf("u8", "u32", "float", "double", "bool", "str")) {
            val presentation = LookupElementPresentation.renderElement(
                HexpatCompletionContributor.createKeywordLookup(type),
            )
            assertEquals(type, presentation.itemText)
            assertEquals("type", presentation.typeText)
            assertSame(HexpatIcons.TYPE, presentation.icon)
        }
        for (keyword in listOf("struct", "fn", "namespace", "import", "return")) {
            val presentation = LookupElementPresentation.renderElement(
                HexpatCompletionContributor.createKeywordLookup(keyword),
            )
            assertEquals(keyword, presentation.itemText)
            assertEquals("keyword", presentation.typeText)
            assertSame(HexpatIcons.KEYWORD, presentation.icon)
        }
    }
}
