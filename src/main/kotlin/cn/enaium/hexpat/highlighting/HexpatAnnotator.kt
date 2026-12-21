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

package cn.enaium.hexpat.highlighting

import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatMacroDefinition
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatResolver
import cn.enaium.hexpat.stub.HexpatNamedStub
import cn.enaium.treesitter.psi.Trees
import com.intellij.psi.stubs.PsiFileStub
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.PsiElement

class HexpatAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        if (element is HexpatMacroDefinition) {
            val macro = element.macro ?: return
            holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(element as PsiElement)
                .textAttributes(HexpatTextAttributes.MACRO)
                .create()
            return
        }
        if (element !is HexpatIdentifier) return
        val key = keyFor(element) ?: return
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
            .range(element as PsiElement)
            .textAttributes(key)
            .create()
    }

    private fun keyFor(identifier: HexpatIdentifier): TextAttributesKey? {
        if (HexpatResolver.isDeclarationName(identifier)) {
            val owner = declarationOwner(identifier) ?: return null
            return declarationKey(owner)
        }

        val resolved = HexpatResolver.resolve(identifier)
        if (resolved is HexpatMacroDefinition) return HexpatTextAttributes.MACRO
        if (resolved != null) return usageKey(resolved)

        return syntacticUsageKey(identifier)
    }

    private fun declarationOwner(identifier: HexpatIdentifier): PsiElement? {
        val parent = identifier.parent ?: return null
        return if (parent.hexpatNodeType() == "qualified_identifier") parent.parent else parent
    }

    private fun declarationKey(element: PsiElement): TextAttributesKey? = when (element.hexpatNodeType()) {
        "function_declaration" -> DefaultLanguageHighlighterColors.FUNCTION_DECLARATION
        "struct_declaration",
        "union_declaration",
        "enum_declaration",
        "bitfield_declaration",
        "using_declaration",
        -> HexpatTextAttributes.TYPE_DEFINITION

        "namespace_declaration" -> HexpatTextAttributes.NAMESPACE
        "enum_entry" -> DefaultLanguageHighlighterColors.CONSTANT
        "parameter" -> DefaultLanguageHighlighterColors.PARAMETER
        "template_parameter" -> HexpatTextAttributes.TYPE_PARAMETER
        "variable_declarator", "pointer_declarator" -> variableKey(element)
        "bitfield_field" -> DefaultLanguageHighlighterColors.INSTANCE_FIELD
        "macro_statement" -> HexpatTextAttributes.MACRO
        "attribute_item" -> HexpatTextAttributes.ATTRIBUTE
        "import_declaration" -> HexpatTextAttributes.NAMESPACE
        else -> null
    }

    private fun usageKey(element: PsiElement): TextAttributesKey? = when (element.hexpatNodeType()) {
        "function_declaration" -> DefaultLanguageHighlighterColors.FUNCTION_CALL
        "struct_declaration",
        "union_declaration",
        "enum_declaration",
        "bitfield_declaration",
        "using_declaration",
        -> HexpatTextAttributes.TYPE_DEFINITION

        "namespace_declaration" -> HexpatTextAttributes.NAMESPACE
        "enum_entry" -> DefaultLanguageHighlighterColors.CONSTANT
        "parameter" -> DefaultLanguageHighlighterColors.PARAMETER
        "template_parameter" -> HexpatTextAttributes.TYPE_PARAMETER
        "variable_declarator", "pointer_declarator", "bitfield_field" -> variableKey(element)
        else -> null
    }

    private fun variableKey(declaration: PsiElement): TextAttributesKey? {
        if (declaration.hexpatNodeType() == "bitfield_field") {
            return DefaultLanguageHighlighterColors.INSTANCE_FIELD
        }
        val stub = (declaration as? HexpatNamedPsiNode)?.greenStub
        if (stub != null) {
            val parent = stub.parentStub
            if (parent is PsiFileStub<*>) return DefaultLanguageHighlighterColors.GLOBAL_VARIABLE
            if (parent is HexpatNamedStub) {
                return when (parent.declarationNodeType) {
                    "struct_declaration", "union_declaration", "bitfield_declaration" ->
                        DefaultLanguageHighlighterColors.INSTANCE_FIELD
                    "namespace_declaration", null -> DefaultLanguageHighlighterColors.GLOBAL_VARIABLE
                    else -> DefaultLanguageHighlighterColors.LOCAL_VARIABLE
                }
            }
        }
        val scope = HexpatResolver.owningScope(declaration) ?: return null
        return when (scope.hexpatNodeType()) {
            "program" -> DefaultLanguageHighlighterColors.GLOBAL_VARIABLE
            "block" -> when (scope.parent?.hexpatNodeType()) {
                "struct_declaration", "union_declaration", "bitfield_declaration" ->
                    DefaultLanguageHighlighterColors.INSTANCE_FIELD
                "namespace_declaration" -> DefaultLanguageHighlighterColors.GLOBAL_VARIABLE
                else -> DefaultLanguageHighlighterColors.LOCAL_VARIABLE
            }
            "for_statement" -> DefaultLanguageHighlighterColors.LOCAL_VARIABLE
            else -> DefaultLanguageHighlighterColors.LOCAL_VARIABLE
        }
    }

    private fun syntacticUsageKey(identifier: HexpatIdentifier): TextAttributesKey? {
        val parent = identifier.parent ?: return null
        val parentType = parent.hexpatNodeType()
        val effectiveParent = if (parentType == "qualified_identifier") parent.parent else parent
        return when (effectiveParent?.hexpatNodeType()) {
            "type" -> HexpatTextAttributes.TYPE_DEFINITION
            "call_expression" -> DefaultLanguageHighlighterColors.FUNCTION_CALL
            "member_expression" -> {
                val children = Trees.getChildren(effectiveParent)
                val last = children.lastOrNull {
                    it is HexpatIdentifier || it.hexpatNodeType() == "parent"
                }
                if (last === identifier) DefaultLanguageHighlighterColors.INSTANCE_FIELD else null
            }
            "macro_statement" -> HexpatTextAttributes.MACRO
            "attribute_item" -> HexpatTextAttributes.ATTRIBUTE
            else -> null
        }
    }
}
