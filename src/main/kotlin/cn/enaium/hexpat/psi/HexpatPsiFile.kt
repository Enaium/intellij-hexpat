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

import cn.enaium.hexpat.HexpatFileType
import cn.enaium.hexpat.HexpatIcons
import cn.enaium.hexpat.HexpatLanguage
import cn.enaium.treesitter.lexer.TreeSitterElementType
import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.ASTNode
import com.intellij.openapi.fileTypes.FileType
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.StubBasedPsiElement
import javax.swing.Icon

class HexpatPsiFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, HexpatLanguage) {
    override fun getFileType(): FileType = HexpatFileType

    override fun getIcon(flags: Int): Icon = HexpatIcons.FILE

    override fun toString(): String = "HexpatFile"
}

fun ASTNode.hexpatNodeType(): String? = (elementType as? TreeSitterElementType)?.nodeType

fun PsiElement.hexpatNodeType(): String? {
    val type = when (this) {
        is StubBasedPsiElement<*> -> elementType
        else -> node?.elementType
    } ?: return null
    return (type as? TreeSitterElementType)?.nodeType
}
