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

import cn.enaium.hexpat.parser.HexpatParserDefinition
import cn.enaium.hexpat.psi.HexpatNamespaceDeclaration
import cn.enaium.hexpat.psi.HexpatScopeDeclaration
import cn.enaium.hexpat.stub.HexpatDeclarationStubType
import cn.enaium.hexpat.stub.HexpatNamedStub
import cn.enaium.hexpat.stub.HexpatStubTypes
import cn.enaium.hexpat.stub.HexpatSymbolIndex
import cn.enaium.treesitter.psi.ScopeNode
import cn.enaium.treesitter.psi.Trees
import cn.enaium.treesitter.stub.TreeSitterStubFileElementType
import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.stubs.DefaultStubBuilder
import com.intellij.psi.stubs.IStubElementType
import com.intellij.psi.stubs.IndexSink
import com.intellij.psi.stubs.PsiFileStubImpl
import com.intellij.psi.stubs.StubElement
import com.intellij.psi.stubs.StubInputStream
import com.intellij.psi.stubs.StubOutputStream
import com.intellij.psi.stubs.StubIndexKey
import com.intellij.util.io.AbstractStringEnumerator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.lang.reflect.Modifier

class HexpatStubSupportTest {
    private val source = """
        enum Opcode : u8 {
            Nop,
        };

        struct Header<T> {
            u32 magic;
        };

        namespace My::NS {
            fn helper(u32 x) {
                return x;
            };
        };

        fn process(u32 input) {
            u32 local = input + 1;
            return local;
        };

        u32 global = process(1);
    """.trimIndent()

    private class TestStubBuilder : DefaultStubBuilder() {
        fun build(root: ASTNode, parentStub: StubElement<*>): StubElement<*> =
            buildStubTreeFor(root, parentStub)
    }

    private fun collectStubs(root: StubElement<*>): List<StubElement<*>> {
        val result = ArrayList<StubElement<*>>()
        fun visit(stub: StubElement<*>) {
            result.add(stub)
            for (child in stub.childrenStubs) visit(child)
        }
        visit(root)
        return result
    }

    private fun buildStubs(): List<StubElement<*>> {
        val ast = parseHexpatAst(source)
        val rootStub = PsiFileStubImpl<PsiFile>(null)
        TestStubBuilder().build(ast, rootStub)
        return collectStubs(rootStub)
    }

    private class RecordingIndexSink : IndexSink {
        val occurrences = ArrayList<String>()

        override fun <Psi : PsiElement, K> occurrence(key: StubIndexKey<K, Psi>, k: K) {
            if (key == HexpatSymbolIndex.KEY && k is String) {
                occurrences.add(k)
            }
        }
    }

    private fun HexpatNamedStub.indexInto(sink: IndexSink) {
        (stubType as HexpatDeclarationStubType).indexStub(this, sink)
    }

    @Test
    fun `stub types are registered as effective rule types and exposed to the stub holder`() {
        val factory = HexpatElementTypes.factory
        for (type in HexpatStubTypes.all) {
            assertSame(type, factory.getRuleElementType(type.nodeType))
            assertNotNull(factory.getRuleIElementType(type.nodeType))
        }

        val stubFields = HexpatStubTypes::class.java.declaredFields.filter { field ->
            Modifier.isStatic(field.modifiers) && IStubElementType::class.java.isAssignableFrom(field.type)
        }
        assertEquals(HexpatStubTypes.all.size, stubFields.size)

        val fileElementType = HexpatTestFixture.parserDefinition.fileNodeType
        assertTrue(fileElementType is TreeSitterStubFileElementType)
        assertEquals(HexpatParserDefinition.STUB_VERSION, (fileElementType as TreeSitterStubFileElementType).stubVersion)
    }

    @Test
    fun `default stub builder creates named declaration stubs from parsed AST`() {
        val stubs = buildStubs().filterIsInstance<HexpatNamedStub>()
        val names = stubs.mapNotNull { it.name }
        assertTrue("process" in names)
        assertTrue("Header" in names)
        assertTrue("Opcode" in names)
        assertTrue("NS" in names)
        assertTrue("helper" in names)
        assertTrue("magic" in names)
        assertTrue("input" in names)
        assertTrue("local" in names)
        assertTrue("global" in names)

        val namespace = stubs.single { it.name == "NS" }
        assertEquals("My::NS", namespace.qualifiedName)
        assertEquals("namespace_declaration", namespace.declarationNodeType)

        val magic = stubs.single { it.name == "magic" }
        val magicPsi = magic.psi
        assertNotNull(magicPsi)
        assertEquals("magic", magicPsi.name)
        assertEquals("magic", magicPsi.greenStub?.name)
        assertSame(magic, magicPsi.greenStub)

        val namespacePsi = namespace.psi
        assertTrue(namespacePsi is HexpatNamespaceDeclaration)
        assertEquals("NS", namespacePsi.name)
        assertEquals("My::NS", (namespacePsi as HexpatNamespaceDeclaration).qualifiedName())
        assertEquals("namespace_declaration", Trees.getNodeType(namespacePsi))
    }

    @Test
    fun `stub index only contains top-level and namespace declarations`() {
        val stubs = buildStubs().filterIsInstance<HexpatNamedStub>()

        fun indexOf(name: String): List<String> {
            val sink = RecordingIndexSink()
            stubs.single { it.name == name }.indexInto(sink)
            return sink.occurrences
        }

        assertEquals(listOf("process"), indexOf("process"))
        assertEquals(listOf("Header"), indexOf("Header"))
        assertEquals(listOf("global"), indexOf("global"))
        assertEquals(listOf("helper"), indexOf("helper"))
        assertTrue(indexOf("NS").containsAll(listOf("NS", "My")))

        assertTrue(indexOf("magic").isEmpty())
        assertTrue(indexOf("input").isEmpty())
        assertTrue(indexOf("local").isEmpty())
        assertTrue(indexOf("Nop").isEmpty())
    }

    @Test
    fun `stub serialization round-trips names and qualified namespace names`() {
        val stubs = buildStubs().filterIsInstance<HexpatNamedStub>()
        val stub = stubs.single { it.name == "NS" }
        val type = stub.stubType as HexpatDeclarationStubType
        val enumerator = TestStringEnumerator()
        val bytes = ByteArrayOutputStream()
        StubOutputStream(bytes, enumerator).use { output ->
            type.serialize(stub, output)
        }
        val restored = StubInputStream(ByteArrayInputStream(bytes.toByteArray()), enumerator).use { input ->
            type.deserialize(input, null)
        }
        assertEquals("NS", restored.name)
        assertEquals("My::NS", restored.qualifiedName)
        assertEquals("${HexpatLanguage.id}:treesitter:namespace_declaration", type.externalId)
    }

    @Test
    fun `stub-only PSI loads names and node types without an AST`() {
        val namespaceStub = HexpatNamedStub(
            parentStub = null,
            elementType = HexpatStubTypes.NAMESPACE_DECLARATION,
            nameText = "NS",
            qualifiedName = "My::NS",
        )
        val namespacePsi = namespaceStub.psi
        assertTrue(namespacePsi is HexpatNamespaceDeclaration)
        assertSame(namespaceStub, namespacePsi.greenStub)
        assertEquals("NS", namespacePsi.name)
        assertEquals("My::NS", (namespacePsi as HexpatNamespaceDeclaration).qualifiedName())
        assertEquals("namespace_declaration", Trees.getNodeType(namespacePsi))

        val functionStub = HexpatNamedStub(
            parentStub = null,
            elementType = HexpatStubTypes.FUNCTION_DECLARATION,
            nameText = "run",
            qualifiedName = null,
        )
        val functionPsi = functionStub.psi
        assertTrue(functionPsi is HexpatScopeDeclaration)
        assertTrue(functionPsi is ScopeNode)
        assertEquals("run", functionPsi.name)
        assertEquals("function_declaration", Trees.getNodeType(functionPsi))
    }

    private class TestStringEnumerator : AbstractStringEnumerator {
        private val values = ArrayList<String>()
        private val ids = HashMap<String, Int>()

        override fun enumerate(value: String?): Int {
            val key = value ?: return 0
            return ids.getOrPut(key) {
                values.add(key)
                values.size
            }
        }

        override fun valueOf(id: Int): String? = values.getOrNull(id - 1)

        override fun close() = Unit
        override fun force() = Unit
        override fun isDirty(): Boolean = false
        override fun markCorrupted() = Unit
    }
}
