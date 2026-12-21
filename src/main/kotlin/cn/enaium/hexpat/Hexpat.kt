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

import cn.enaium.treesitter.lexer.RuleIElementType
import cn.enaium.treesitter.lexer.TokenIElementType
import cn.enaium.hexpat.stub.HexpatStubTypes
import cn.enaium.treesitter.lexer.TreeSitterElementTypeFactory
import cn.enaium.treesitter.languages.hexpat.TreeSitterHexpat
import com.intellij.lang.Language
import com.intellij.openapi.fileTypes.LanguageFileType
import io.github.treesitter.ktreesitter.Language as TreeSitterLanguage
import javax.swing.Icon

object HexpatLanguage : Language("Hexpat")

val hexpatTreeSitterLanguage: TreeSitterLanguage by lazy {
    TreeSitterLanguage(TreeSitterHexpat.language())
}

object HexpatFileType : LanguageFileType(HexpatLanguage) {
    override fun getName(): String = "ImHex Pattern"

    override fun getDescription(): String = "ImHex Pattern Language (hexpat) file"

    override fun getDefaultExtension(): String = "hexpat"

    override fun getIcon(): Icon = HexpatIcons.FILE
}

object HexpatElementTypes {
    const val COMMENT_SYMBOL_NAME = "comment"
    const val IDENTIFIER_SYMBOL_NAME = "identifier"

    val factory: TreeSitterElementTypeFactory by lazy {
        TreeSitterElementTypeFactory.defineLanguageIElementTypes(
            HexpatLanguage,
            hexpatTreeSitterLanguage,
            setOf(COMMENT_SYMBOL_NAME),
            HexpatStubTypes.all,
        )
    }

    val identifier: TokenIElementType
        get() = factory.getTokenIElementType(IDENTIFIER_SYMBOL_NAME)
            ?: error("Hexpat grammar has no '$IDENTIFIER_SYMBOL_NAME' token")

    fun token(nodeType: String): TokenIElementType? = factory.getTokenIElementType(nodeType)

    fun rule(nodeType: String): RuleIElementType? = factory.getRuleIElementType(nodeType)
}
