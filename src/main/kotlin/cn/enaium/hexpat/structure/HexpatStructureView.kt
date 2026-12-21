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

package cn.enaium.hexpat.structure

import cn.enaium.hexpat.HexpatIcons
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatNamespaceDeclaration
import cn.enaium.hexpat.psi.HexpatPsiFile
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.psi.Trees
import com.intellij.ide.structureView.StructureViewBuilder
import com.intellij.ide.structureView.StructureViewModel
import com.intellij.ide.structureView.StructureViewModelBase
import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.lang.PsiStructureViewFactory
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace
import com.intellij.ide.util.treeView.smartTree.TreeElement
import javax.swing.Icon

class HexpatStructureViewFactory : PsiStructureViewFactory {
    override fun getStructureViewBuilder(psiFile: PsiFile): StructureViewBuilder? {
        if (psiFile !is HexpatPsiFile) return null
        return object : TreeBasedStructureViewBuilder() {
            override fun createStructureViewModel(editor: Editor?): StructureViewModel =
                StructureViewModelBase(psiFile, editor, HexpatStructureViewElement(psiFile))
        }
    }
}

internal class HexpatStructureViewElement(
    private val element: PsiElement,
) : StructureViewTreeElement {
    override fun getValue(): Any = element

    override fun getPresentation(): ItemPresentation = object : ItemPresentation {
        override fun getPresentableText(): String? = presentationText(element)
        override fun getLocationString(): String? = presentationLocation(element)
        override fun getIcon(unused: Boolean): Icon? = presentationIcon(element)
    }

    override fun getChildren(): Array<TreeElement> =
        collectChildren(element)
            .map { HexpatStructureViewElement(it) as TreeElement }
            .toTypedArray()

    override fun navigate(requestFocus: Boolean) {
        val target = element
        val virtualFile = target.containingFile?.viewProvider?.virtualFile ?: return
        val offset = target.textOffset.coerceAtLeast(0)
        OpenFileDescriptor(target.project, virtualFile, offset).navigate(requestFocus)
    }

    override fun canNavigate(): Boolean = element.isValid

    override fun canNavigateToSource(): Boolean = element.isValid

    companion object {
        private val SKIPPED = setOf(
            "parameter",
            "template_parameter",
            "parameter_list",
        )

        private fun collectChildren(root: PsiElement): List<PsiElement> {
            val rootType = root.hexpatNodeType()
            if (rootType == "function_declaration") return emptyList()
            val result = ArrayList<PsiElement>()
            fun visit(current: PsiElement) {
                for (child in Trees.getChildren(current)) {
                    if (child is PsiWhiteSpace || child is PsiComment) continue
                    if (child is HexpatNamedPsiNode) {
                        if (child.hexpatNodeType() !in SKIPPED) {
                            result.add(child)
                        }
                    } else if (child.node?.firstChildNode != null) {
                        visit(child)
                    }
                }
            }
            visit(root)
            return result.sortedBy { it.textOffset }
        }

        private fun presentationText(element: PsiElement): String? = when {
            element is HexpatPsiFile -> element.name
            element is HexpatNamedPsiNode -> {
                if (element.hexpatNodeType() == "namespace_declaration") {
                    (element as? HexpatNamespaceDeclaration)?.qualifiedName() ?: element.name
                } else {
                    element.name
                }
            }
            else -> element.text.take(40)
        }

        private fun presentationLocation(element: PsiElement): String? = when (element) {
            is HexpatPsiFile -> null
            else -> when (element.hexpatNodeType()) {
                "function_declaration" -> "function"
                "struct_declaration" -> "struct"
                "union_declaration" -> "union"
                "enum_declaration" -> "enum"
                "enum_entry" -> "enumerator"
                "bitfield_declaration" -> "bitfield"
                "using_declaration" -> "type alias"
                "namespace_declaration" -> "namespace"
                "bitfield_field" -> "field"
                "variable_declarator", "pointer_declarator" -> "variable"
                else -> null
            }
        }

        private fun presentationIcon(element: PsiElement): Icon? = when (element) {
            is HexpatPsiFile -> HexpatIcons.FILE
            is HexpatNamedPsiNode -> HexpatIcons.forDeclaration(element)
            else -> null
        }
    }
}
