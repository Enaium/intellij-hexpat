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

package cn.enaium.hexpat.lang

import cn.enaium.hexpat.HexpatElementTypes
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.lexer.TreeSitterLexer
import com.intellij.lang.cacheBuilder.DefaultWordsScanner
import com.intellij.lang.cacheBuilder.WordsScanner
import com.intellij.lang.findUsages.FindUsagesProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.tree.TokenSet

class HexpatFindUsagesProvider : FindUsagesProvider {
    override fun getWordsScanner(): WordsScanner {
        val factory = HexpatElementTypes.factory
        val identifier = HexpatElementTypes.identifier
        val literals = factory.createTokenSetByNodeTypes("string", "char_literal")
        val skipped = TokenSet.create(
            *factory.tokenIElementTypes.filter { type ->
                type != identifier && !factory.commentTokens.contains(type) && !literals.contains(type)
            }.toTypedArray(),
        )
        return DefaultWordsScanner(
            TreeSitterLexer(factory),
            TokenSet.create(identifier),
            factory.commentTokens,
            literals,
            skipped,
            TokenSet.EMPTY,
        )
    }

    override fun canFindUsagesFor(element: PsiElement): Boolean = element is HexpatNamedPsiNode

    override fun getHelpId(element: PsiElement): String? = null

    override fun getType(element: PsiElement): String = when (element.hexpatNodeType()) {
        "function_declaration" -> "function"
        "struct_declaration" -> "struct"
        "union_declaration" -> "union"
        "enum_declaration" -> "enum"
        "bitfield_declaration" -> "bitfield"
        "namespace_declaration" -> "namespace"
        "using_declaration" -> "type alias"
        "enum_entry" -> "enum entry"
        "parameter" -> "parameter"
        "template_parameter" -> "template parameter"
        "variable_declarator", "pointer_declarator" -> "variable"
        "bitfield_field" -> "bitfield field"
        else -> "symbol"
    }

    override fun getDescriptiveName(element: PsiElement): String =
        (element as? PsiNamedElement)?.name ?: element.text

    override fun getNodeText(element: PsiElement, useFullName: Boolean): String =
        (element as? PsiNamedElement)?.name ?: element.text
}
