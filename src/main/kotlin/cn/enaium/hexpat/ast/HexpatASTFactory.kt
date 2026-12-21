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

package cn.enaium.hexpat.ast

import cn.enaium.hexpat.HexpatElementTypes
import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatIncludeDirective
import cn.enaium.hexpat.psi.HexpatMacroDefinition
import cn.enaium.hexpat.psi.HexpatStringLiteral
import cn.enaium.treesitter.lexer.TokenIElementType
import com.intellij.lang.DefaultASTFactoryImpl
import com.intellij.psi.impl.source.tree.LeafElement
import com.intellij.psi.tree.IElementType

/**
 * Creates custom PSI leaves for identifiers, string literals, and preprocessor
 * `#include` directives while keeping the default comment/whitespace handling
 * of [DefaultASTFactoryImpl].
 */
class HexpatASTFactory : DefaultASTFactoryImpl() {
    override fun createLeaf(type: IElementType, text: CharSequence): LeafElement {
        val nodeType = (type as? TokenIElementType)?.nodeType
        return when (nodeType) {
            HexpatElementTypes.IDENTIFIER_SYMBOL_NAME -> HexpatIdentifier(type, text)
            "preproc_include" -> HexpatIncludeDirective(type, text)
            "preproc_define" -> HexpatMacroDefinition(type, text)
            "string" -> HexpatStringLiteral(type, text)
            else -> super.createLeaf(type, text)
        }
    }
}
