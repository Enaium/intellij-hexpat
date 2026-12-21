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

package cn.enaium.hexpat.stub

import cn.enaium.hexpat.HexpatLanguage
import cn.enaium.hexpat.psi.HexpatDeclaration
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatNamespaceDeclaration
import cn.enaium.hexpat.psi.HexpatScopeDeclaration
import cn.enaium.treesitter.stub.TreeSitterStubElementType
import com.intellij.lang.ASTNode
import com.intellij.psi.stubs.IndexSink
import com.intellij.psi.stubs.PsiFileStub
import com.intellij.psi.stubs.StubElement
import com.intellij.psi.stubs.StubInputStream
import com.intellij.psi.stubs.StubOutputStream

private val SCOPE_DECLARATION_NODES = setOf(
    "function_declaration",
    "struct_declaration",
    "union_declaration",
    "enum_declaration",
    "bitfield_declaration",
)

class HexpatDeclarationStubType(
    nodeType: String,
) : TreeSitterStubElementType<HexpatNamedPsiNode, HexpatNamedStub>(
    symbol = null,
    nodeType = nodeType,
    isNamed = true,
    language = HexpatLanguage,
) {
    override fun createPsi(node: ASTNode): HexpatNamedPsiNode = when (nodeType) {
        in SCOPE_DECLARATION_NODES -> HexpatScopeDeclaration(node)
        "namespace_declaration" -> HexpatNamespaceDeclaration(node)
        else -> HexpatDeclaration(node)
    }

    override fun createPsi(stub: HexpatNamedStub): HexpatNamedPsiNode = when (nodeType) {
        in SCOPE_DECLARATION_NODES -> HexpatScopeDeclaration(stub, this)
        "namespace_declaration" -> HexpatNamespaceDeclaration(stub, this)
        else -> HexpatDeclaration(stub, this)
    }

    override fun createStub(psi: HexpatNamedPsiNode, parentStub: StubElement<*>?): HexpatNamedStub {
        val qualifiedName = (psi as? HexpatNamespaceDeclaration)?.qualifiedName()
        return HexpatNamedStub(parentStub, this, psi.name, qualifiedName)
    }

    override fun serialize(stub: HexpatNamedStub, dataStream: StubOutputStream) {
        dataStream.writeUTFFast(stub.name ?: "")
        dataStream.writeUTFFast(stub.qualifiedName ?: "")
    }

    override fun deserialize(dataStream: StubInputStream, parentStub: StubElement<*>?): HexpatNamedStub =
        HexpatNamedStub(
            parentStub = parentStub,
            elementType = this,
            nameText = dataStream.readUTFFast().ifEmpty { null },
            qualifiedName = dataStream.readUTFFast().ifEmpty { null },
        )

    override fun indexStub(stub: HexpatNamedStub, sink: IndexSink) {
        if (!isExportedStub(stub)) return
        val name = stub.name ?: return
        sink.occurrence(HexpatSymbolIndex.KEY, name)
        stub.qualifiedName?.split("::")?.forEach { segment ->
            if (segment.isNotEmpty() && segment != name) {
                sink.occurrence(HexpatSymbolIndex.KEY, segment)
            }
        }
    }

    private fun isExportedStub(stub: HexpatNamedStub): Boolean {
        val parent = stub.parentStub ?: return false
        if (parent is PsiFileStub<*>) return true
        return parent is HexpatNamedStub && parent.declarationNodeType == "namespace_declaration"
    }
}
