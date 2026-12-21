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

package cn.enaium.hexpat.resolve

import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.psi.Trees
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.PsiWhiteSpace

/**
 * Lightweight, best-effort type inference for hexpat expressions.
 *
 * The pattern language has no full type checker, but most member access can be
 * resolved once the declared type of a variable/parameter/field is known.
 */
object HexpatTypeInference {
    private val TYPE_DECLARATION_TYPES = setOf(
        "struct_declaration",
        "union_declaration",
        "enum_declaration",
        "bitfield_declaration",
        "using_declaration",
    )

    fun typeNameOfExpression(element: PsiElement?, depth: Int = 0): String? {
        if (element == null || depth > 16) return null
        val type = element.hexpatNodeType()
        return when {
            type == "identifier" && element is HexpatIdentifier -> {
                val resolved = HexpatResolver.resolve(element) ?: return null
                declaredTypeName(resolved)
            }
            type == "qualified_identifier" -> {
                val last = Trees.getDescendants(element)
                    .filterIsInstance<HexpatIdentifier>()
                    .lastOrNull { HexpatResolver.isReferenceIdentifier(it) } ?: return null
                val resolved = HexpatResolver.resolve(last) ?: return null
                declaredTypeName(resolved)
            }
            type == "member_expression" -> {
                val children = Trees.getChildren(element)
                val dot = children.indexOfFirst { it.text == "." }
                if (dot <= 0) return null
                val objectNode = children.take(dot).lastOrNull {
                    it !is PsiWhiteSpace && it !is PsiComment && it.text != "."
                }
                val property = children.drop(dot + 1).lastOrNull { it is HexpatIdentifier } ?: return null
                val objectTypeName = typeNameOfExpression(objectNode, depth + 1) ?: return null
                val typeDeclaration = HexpatResolver.resolveTypeName(property, objectTypeName) ?: return null
                val member = HexpatResolver.membersOf(typeDeclaration).firstOrNull { it.name == property.text }
                    ?: return null
                declaredTypeName(member)
            }
            type == "subscript_expression" -> {
                val objectNode = Trees.getChildren(element).firstOrNull { it.text != "[" && it.text != "]" }
                typeNameOfExpression(objectNode, depth + 1)
            }
            type == "parenthesized_expression" -> {
                val inner = Trees.getChildren(element)
                    .firstOrNull { it.text != "(" && it.text != ")" }
                typeNameOfExpression(inner, depth + 1)
            }
            type == "type" -> typeNameOfTypeNode(element)
            element.text == "this" -> {
                enclosingTypeDeclaration(element)?.let { (it as? PsiNamedElement)?.name ?: typeNameOfTypeNode(it) }
            }
            element.text == "parent" -> {
                val enclosing = enclosingTypeDeclaration(element)
                enclosing?.parent?.let { parent ->
                    var current: PsiElement? = parent
                    while (current != null) {
                        if (current.hexpatNodeType() in TYPE_DECLARATION_TYPES) {
                            return (current as? PsiNamedElement)?.name
                        }
                        current = current.parent
                    }
                }
                null
            }
            element is HexpatNamedPsiNode -> declaredTypeName(element)
            else -> null
        }
    }

    fun declaredTypeName(declaration: PsiElement): String? {
        val type = declaration.hexpatNodeType()
        if (type in TYPE_DECLARATION_TYPES) {
            return (declaration as? PsiNamedElement)?.name
        }
        val direct = directTypeNode(declaration)
        if (direct != null) return typeNameOfTypeNode(direct)
        var parent = declaration.parent
        var steps = 0
        while (parent != null && steps < 6) {
            val parentType = parent.hexpatNodeType()
            if (parentType == "variable_declaration" ||
                parentType == "variable_declaration_no_semicolon" ||
                parentType == "parameter" ||
                parentType == "using_declaration" ||
                parentType == "pointer_declarator"
            ) {
                directTypeNode(parent)?.let { return typeNameOfTypeNode(it) }
            }
            if (parent.hexpatNodeType() == "function_declaration") break
            parent = parent.parent
            steps++
        }
        return null
    }

    fun typeNameOfTypeNode(typeNode: PsiElement): String? {
        if (typeNode.hexpatNodeType() != "type" && typeNode.hexpatNodeType() != "pointed_type") {
            return typeNode.text.takeIf { it.isNotBlank() }
        }
        val child = Trees.getChildren(typeNode).firstOrNull {
            it.hexpatNodeType() == "builtin_type" ||
                it is HexpatIdentifier ||
                it.hexpatNodeType() == "qualified_identifier"
        } ?: return null
        return child.text.trim().takeIf { it.isNotEmpty() }
    }

    private fun directTypeNode(element: PsiElement): PsiElement? =
        Trees.getChildren(element).firstOrNull {
            it.hexpatNodeType() == "type" || it.hexpatNodeType() == "pointed_type"
        }

    private fun enclosingTypeDeclaration(element: PsiElement): PsiElement? {
        var current = element.parent
        while (current != null) {
            if (current.hexpatNodeType() in TYPE_DECLARATION_TYPES) return current
            current = current.parent
        }
        return null
    }
}
