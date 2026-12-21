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

import cn.enaium.hexpat.HexpatElementTypes
import cn.enaium.treesitter.lexer.TokenIElementType
import cn.enaium.treesitter.lexer.TreeSitterLexer
import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.psi.tree.IElementType

class HexpatSyntaxHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer(): Lexer = TreeSitterLexer(HexpatElementTypes.factory)

    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> {
        val nodeType = (tokenType as? TokenIElementType)?.nodeType ?: return TextAttributesKey.EMPTY_ARRAY
        val key = when (nodeType) {
            "comment" -> DefaultLanguageHighlighterColors.LINE_COMMENT
            "number", "float_constant", "nan", "inf" -> DefaultLanguageHighlighterColors.NUMBER
            "string", "char_literal" -> DefaultLanguageHighlighterColors.STRING
            "boolean_literal", "true", "false", "null", "_" -> DefaultLanguageHighlighterColors.CONSTANT
            "this", "parent", "dollar" -> DefaultLanguageHighlighterColors.PREDEFINED_SYMBOL
            "builtin_type" -> HexpatTextAttributes.BUILTIN_TYPE
            "identifier" -> DefaultLanguageHighlighterColors.IDENTIFIER
            in PREPROCESSOR_DIRECTIVES -> HexpatTextAttributes.PREPROCESSOR
            in BUILTIN_TYPES -> HexpatTextAttributes.BUILTIN_TYPE
            in KEYWORDS -> DefaultLanguageHighlighterColors.KEYWORD
            in OPERATORS -> DefaultLanguageHighlighterColors.OPERATION_SIGN
            ".", "::" -> DefaultLanguageHighlighterColors.DOT
            "," -> DefaultLanguageHighlighterColors.COMMA
            ";" -> DefaultLanguageHighlighterColors.SEMICOLON
            "(", ")" -> DefaultLanguageHighlighterColors.PARENTHESES
            "[", "]", "[[" -> DefaultLanguageHighlighterColors.BRACKETS
            "{", "}" -> DefaultLanguageHighlighterColors.BRACES
            else -> null
        }
        return if (key == null) TextAttributesKey.EMPTY_ARRAY else pack(key)
    }

    companion object {
        private val PREPROCESSOR_DIRECTIVES = setOf(
            "preproc_include",
            "preproc_define",
            "preproc_undef",
            "preproc_ifdef",
            "preproc_ifndef",
            "preproc_endif",
            "preproc_error",
            "preproc_pragma",
        )

        val BUILTIN_TYPES: Set<String> = setOf(
            "auto", "any",
            "u8", "u16", "u24", "u32", "u48", "u64", "u96", "u128",
            "s8", "s16", "s24", "s32", "s48", "s64", "s96", "s128",
            "float", "double", "bool", "char", "char16", "str",
        )

        val KEYWORDS: Set<String> = BUILTIN_TYPES + setOf(
            "if", "else", "while", "for", "match", "try", "catch", "break", "continue", "return",
            "struct", "union", "enum", "bitfield", "fn", "using", "namespace",
            "import", "from", "as",
            "ref", "const", "in", "out", "le", "be", "unsigned", "signed", "padding",
            "addressof", "sizeof", "typenameof",
        )

        private val OPERATORS = setOf(
            "+", "-", "*", "/", "%", "&", "|", "^", "~", "!",
            "==", "!=", "<", ">", "<=", ">=", "&&", "||", "^^",
            "=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=",
            "?", ":", "@", "...",
        )
    }
}
