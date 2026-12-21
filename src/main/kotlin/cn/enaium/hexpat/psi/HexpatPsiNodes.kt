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

package cn.enaium.hexpat.psi

import cn.enaium.hexpat.HexpatIcons
import cn.enaium.hexpat.resolve.HexpatFileReference
import cn.enaium.hexpat.resolve.HexpatFileResolver
import cn.enaium.hexpat.resolve.HexpatResolver
import cn.enaium.hexpat.stub.HexpatNamedStub
import cn.enaium.treesitter.psi.ScopeNode
import cn.enaium.treesitter.psi.TreeSitterPsiLeafNode
import cn.enaium.treesitter.psi.TreeSitterPsiNode
import cn.enaium.treesitter.psi.TreeSitterStubBasedPsiNode
import cn.enaium.treesitter.psi.Trees
import com.intellij.lang.ASTNode
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.PsiReference
import com.intellij.psi.impl.source.tree.LeafPsiElement
import com.intellij.psi.stubs.IStubElementType
import com.intellij.psi.tree.IElementType
import javax.swing.Icon

open class HexpatPsiNode(node: ASTNode) : TreeSitterPsiNode(node) {
    val hexpatType: String? get() = hexpatNodeType()
}

open class HexpatScopePsiNode(node: ASTNode) : HexpatPsiNode(node), ScopeNode {
    override fun resolve(element: PsiNamedElement): PsiElement? =
        HexpatResolver.resolveInScope(this, element.name) ?: context?.resolve(element)
}

open class HexpatNamedPsiNode : TreeSitterStubBasedPsiNode<HexpatNamedStub>, PsiNameIdentifierOwner {
    constructor(node: ASTNode) : super(node)

    constructor(stub: HexpatNamedStub, elementType: IStubElementType<*, *>) : super(stub, elementType)

    val hexpatType: String? get() = hexpatNodeType()

    override fun getNameIdentifier(): PsiElement? = findNameIdentifier()

    override fun getName(): String? = greenStub?.name ?: nameIdentifier?.text

    override fun setName(name: String): PsiElement {
        val identifier = nameIdentifier as? LeafPsiElement ?: return this
        identifier.replaceWithText(name)
        return this
    }

    override fun getTextOffset(): Int = nameIdentifier?.textOffset ?: super.getTextOffset()

    override fun getIcon(flags: Int): Icon = HexpatIcons.forDeclaration(this)

    protected open fun findNameIdentifier(): PsiElement? {
        for (child in children) {
            if (child is HexpatIdentifier) return child
        }
        return null
    }
}

class HexpatDeclaration : HexpatNamedPsiNode {
    constructor(node: ASTNode) : super(node)

    constructor(stub: HexpatNamedStub, elementType: IStubElementType<*, *>) : super(stub, elementType)
}

open class HexpatScopeDeclaration : HexpatNamedPsiNode, ScopeNode {
    constructor(node: ASTNode) : super(node)

    constructor(stub: HexpatNamedStub, elementType: IStubElementType<*, *>) : super(stub, elementType)

    override fun resolve(element: PsiNamedElement): PsiElement? =
        HexpatResolver.resolveInScope(this, element.name) ?: context?.resolve(element)
}

class HexpatNamespaceDeclaration : HexpatScopeDeclaration {
    constructor(node: ASTNode) : super(node)

    constructor(stub: HexpatNamedStub, elementType: IStubElementType<*, *>) : super(stub, elementType)

    fun qualifiedName(): String? {
        greenStub?.let { stub -> return stub.qualifiedName ?: stub.name }
        val qualified = children.firstOrNull { it.hexpatNodeType() == "qualified_identifier" }
        if (qualified != null) {
            val segments = Trees.getChildren(qualified)
                .filterIsInstance<HexpatIdentifier>()
                .map { it.text }
            if (segments.isNotEmpty()) return segments.joinToString("::")
            return qualified.text
        }
        return findNameIdentifier()?.text
    }

    override fun findNameIdentifier(): PsiElement? {
        super.findNameIdentifier()?.let { return it }
        val qualified = children.firstOrNull { it.hexpatNodeType() == "qualified_identifier" } ?: return null
        return Trees.getChildren(qualified).filterIsInstance<HexpatIdentifier>().lastOrNull()
    }
}

class HexpatImportDeclaration(node: ASTNode) : HexpatPsiNode(node)

class HexpatIdentifier(type: IElementType, text: CharSequence) : TreeSitterPsiLeafNode(type, text) {
    override fun getReference(): PsiReference? {
        val parent = parent ?: return null
        val importDeclaration = when (parent.hexpatNodeType()) {
            "import_declaration" -> parent
            "qualified_identifier" -> parent.parent?.takeIf { it.hexpatNodeType() == "import_declaration" }
            else -> null
        }
        if (importDeclaration != null) {
            val info = HexpatFileResolver.parseImport(importDeclaration) ?: return null
            return HexpatFileReference(
                element = this,
                pathText = info.path,
                rangeInElement = TextRange(0, textLength),
                dotted = !info.pathIsString,
                relativeFirst = true,
            )
        }
        return if (HexpatResolver.isReferenceIdentifier(this)) HexpatReference(this) else null
    }

    override fun getReferences(): Array<PsiReference> =
        getReference()?.let { arrayOf(it) } ?: PsiReference.EMPTY_ARRAY
}
