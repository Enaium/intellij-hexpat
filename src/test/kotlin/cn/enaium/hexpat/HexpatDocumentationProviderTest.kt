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

import cn.enaium.hexpat.documentation.HexpatDocumentationProvider
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatDocumentationProviderTest {
    private val provider = HexpatDocumentationProvider()

    @Test
    fun `renders block doc comments for declarations`() {
        val file = parseHexpat(
            """
                /*!
                    File level documentation.
                */
                namespace auto demo::core {
                    /**
                        A type representing a selection.
                        Use `Selection` carefully.
                    */
                    struct Selection {
                        bool valid;
                    };

                    /**
                        Returns the current selection.
                        @param index The selection index
                        @param [flags] Extra flags
                        @return The current selection
                        @warning deprecated
                    */
                    fn get_selection(u32 index) {
                        return index;
                    };

                    enum Mode : u8 {
                        /**
                            First mode.
                        */
                        First = 0,
                    };
                }
            """.trimIndent(),
        )

        val selection = file.declarations("Selection").single()
        val selectionDoc = provider.generateDoc(selection, null)
        assertNotNull(selectionDoc)
        assertTrue(selectionDoc!!.contains("<code>struct Selection</code>"))
        assertTrue(selectionDoc.contains("<p>A type representing a selection. Use <code>Selection</code> carefully.</p>"))

        val function = file.declarations("get_selection").single()
        val functionDoc = provider.generateDoc(function, null)!!
        assertTrue(functionDoc.contains("<code>fn get_selection(u32 index)</code>"))
        assertTrue(functionDoc.contains("<h4>Parameters</h4>"))
        assertTrue(functionDoc.contains("<dt><code>index</code></dt><dd>The selection index</dd>"))
        assertTrue(functionDoc.contains("<dt><code>[flags]</code></dt><dd>Extra flags</dd>"))
        assertTrue(functionDoc.contains("<b>Returns:</b> The current selection"))
        assertTrue(functionDoc.contains("<b>Warning:</b> deprecated"))

        val enumEntry = file.declarations("First").single()
        val enumDoc = provider.generateDoc(enumEntry, null)!!
        assertTrue(enumDoc.contains("<code>enum entry First</code>"))
        assertTrue(enumDoc.contains("First mode."))

        val namespace = file.declarations("core").single()
        val namespaceDoc = provider.generateDoc(namespace, null)!!
        assertTrue(namespaceDoc.contains("<code>namespace demo::core</code>"))
        assertTrue(namespaceDoc.contains("File level documentation."))

        assertEquals(functionDoc, provider.generateHoverDoc(function, null))
        val quickInfo = provider.getQuickNavigateInfo(function, null)!!
        assertTrue(quickInfo.contains("<code>fn get_selection(u32 index)</code>"))
        assertTrue(quickInfo.contains("Returns the current selection."))
    }

    @Test
    fun `resolves references and hover offsets to documented targets`() {
        val file = parseHexpat(
            """
                /** Documentation for Worker. */
                struct Worker {
                    u32 id;
                };

                /** Documentation for build. */
                fn build(Worker worker) {
                    return worker.id;
                };

                fn use() {
                    Worker current;
                    return build(current);
                };
            """.trimIndent(),
        )

        val worker = file.declarations("Worker").single()
        val reference = file.allIdentifiers("Worker").first { it !== worker.nameIdentifier }
        val docFromReference = provider.generateDoc(reference, null)
        assertNotNull(docFromReference)
        assertTrue(docFromReference!!.contains("Documentation for Worker."))

        val referenceOffset = reference.textOffset
        assertSame(worker, provider.resolveTargetAt(file, referenceOffset))

        val declarationOffset = worker.nameIdentifier!!.textOffset
        assertSame(worker, provider.resolveTargetAt(file, declarationOffset))

        val build = file.declarations("build").single()
        val buildReference = file.allIdentifiers("build").first { it !== build.nameIdentifier }
        assertTrue(provider.generateDoc(buildReference, null)!!.contains("Documentation for build."))
        assertSame(build, provider.resolveTarget(buildReference))
    }

    @Test
    fun `reads documentation from imported internal library-like files`() {
        val tree = HexpatTestFixture.createFileTree(
            mapOf(
                "main.hexpat" to """
                    import lib.demo;

                    fn run() {
                        return lib::demo::helper(1);
                    };
                """.trimIndent(),
                "lib/demo.hexpat" to """
                    /*!
                        Demo library namespace.
                    */
                    namespace auto lib::demo {
                        /**
                            Helps with values.
                            @param value The input value
                            @return The processed value
                        */
                        fn helper(u32 value) {
                            return value;
                        };
                    }
                """.trimIndent(),
            ),
        )
        val main = tree.getValue("main.hexpat")
        val helper = main.allIdentifiers("helper").single().reference?.resolve() as? HexpatNamedPsiNode
        assertNotNull(helper)
        val doc = provider.generateDoc(helper!!, null)!!
        assertTrue(doc.contains("<code>fn helper(u32 value)</code>"))
        assertTrue(doc.contains("Helps with values."))
        assertTrue(doc.contains("<dt><code>value</code></dt><dd>The input value</dd>"))
        assertTrue(doc.contains("<b>Returns:</b> The processed value"))
    }

    @Test
    fun `does not treat regular comments as documentation`() {
        val file = parseHexpat(
            """
                /* Ordinary comment. */
                u32 value = 1;

                fn plain() {
                    return value;
                };
            """.trimIndent(),
        )
        val value = file.declarations("value").single()
        val doc = provider.generateDoc(value, null)!!
        assertTrue(doc.contains("<code>variable value</code>"))
        assertTrue(!doc.contains("Ordinary comment."))

        val plain = file.declarations("plain").single()
        assertTrue(provider.generateDoc(plain, null)!!.contains("<code>fn plain()</code>"))
        assertNull(provider.resolveTarget(null))
    }

    @Test
    fun `provides documentation for completion lookup items`() {
        val file = parseHexpat(
            """
                /** Lookup docs. */
                struct Item {};
            """.trimIndent(),
        )
        val item = file.declarations("Item").single()
        val lookupElement = provider.getDocumentationElementForLookupItem(
            HexpatTestFixture.psiManager,
            item,
            file,
        )
        assertSame(item, lookupElement)
        assertNotNull(provider.generateDoc(lookupElement!!, null)?.takeIf { it.contains("Lookup docs.") })
    }
}
