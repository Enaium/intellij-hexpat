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

import cn.enaium.treesitter.stub.TreeSitterStubElementType
import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement

fun createHexpatPsiElement(node: ASTNode): PsiElement {
    val elementType = node.elementType
    if (elementType is TreeSitterStubElementType<*, *>) {
        return elementType.createPsi(node)
    }
    return when (node.hexpatNodeType()) {
        "program", "block", "for_statement" -> HexpatScopePsiNode(node)
        "function_declaration",
        "struct_declaration",
        "union_declaration",
        "enum_declaration",
        "bitfield_declaration",
        -> HexpatScopeDeclaration(node)

        "namespace_declaration" -> HexpatNamespaceDeclaration(node)
        "import_declaration" -> HexpatImportDeclaration(node)
        "variable_declarator",
        "pointer_declarator",
        "parameter",
        "enum_entry",
        "using_declaration",
        "bitfield_field",
        "template_parameter",
        -> HexpatDeclaration(node)

        else -> HexpatPsiNode(node)
    }
}
