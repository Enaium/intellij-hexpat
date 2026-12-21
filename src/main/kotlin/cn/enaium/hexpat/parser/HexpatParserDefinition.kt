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

package cn.enaium.hexpat.parser

import cn.enaium.hexpat.HexpatElementTypes
import cn.enaium.hexpat.HexpatLanguage
import cn.enaium.hexpat.hexpatTreeSitterLanguage
import cn.enaium.hexpat.psi.HexpatPsiFile
import cn.enaium.hexpat.psi.createHexpatPsiElement
import cn.enaium.hexpat.stub.HexpatStubTypes
import cn.enaium.treesitter.parser.TreeSitterParserDefinition
import cn.enaium.treesitter.stub.TreeSitterStubFileElementType
import com.intellij.lang.ASTNode
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

class HexpatParserDefinition : TreeSitterParserDefinition(
    psiLanguage = HexpatLanguage,
    treeSitterLanguage = hexpatTreeSitterLanguage,
    commentSymbolNames = setOf(HexpatElementTypes.COMMENT_SYMBOL_NAME),
    fileElementType = TreeSitterStubFileElementType(HexpatLanguage, STUB_VERSION),
    stubElementTypes = HexpatStubTypes.all,
) {
    override fun createFile(viewProvider: FileViewProvider): PsiFile = HexpatPsiFile(viewProvider)

    override fun createElement(node: ASTNode): PsiElement = createHexpatPsiElement(node)

    companion object {
        const val STUB_VERSION: Int = 1
    }
}
