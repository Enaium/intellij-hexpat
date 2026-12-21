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

package cn.enaium.hexpat.documentation

import cn.enaium.hexpat.HexpatLanguage
import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import com.intellij.lang.documentation.DocumentationProvider
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil

/**
 * Provides hover/quick documentation for declarations and references.
 *
 * Documentation comments (two-asterisk or exclamation-mark block comments) are read from the
 * declaration's file, including resolved declarations in included/imported
 * ImHex internal libraries. Javadoc-style tags such as `@param`, `@return`,
 * `@tparam`, and `@warning` are rendered into simple HTML.
 */
class HexpatDocumentationProvider : DocumentationProvider {
    override fun getCustomDocumentationElement(
        editor: Editor,
        file: PsiFile,
        contextElement: PsiElement?,
        targetOffset: Int,
    ): PsiElement? {
        if (file.language != HexpatLanguage) return null
        return resolveTargetAt(file, targetOffset) ?: resolveTarget(contextElement)
    }

    override fun generateDoc(element: PsiElement, originalElement: PsiElement?): String? {
        val target = resolveTarget(element) ?: return null
        return HexpatDocComments.renderDocumentation(target)
    }

    override fun generateHoverDoc(element: PsiElement, originalElement: PsiElement?): String? =
        generateDoc(element, originalElement)

    override fun getQuickNavigateInfo(element: PsiElement, originalElement: PsiElement?): String? {
        val target = resolveTarget(element) ?: return null
        return HexpatDocComments.renderQuickInfo(target)
    }

    override fun getDocumentationElementForLookupItem(
        manager: PsiManager,
        obj: Any?,
        context: PsiElement?,
    ): PsiElement? {
        val element = obj as? PsiElement ?: return null
        return resolveTarget(element)
    }

    override fun getDocumentationElementForLink(
        manager: PsiManager,
        link: String?,
        context: PsiElement?,
    ): PsiElement? = null

    internal fun resolveTargetAt(file: PsiFile, offset: Int): HexpatNamedPsiNode? {
        val element = file.findElementAt(offset) ?: return null
        return resolveTarget(element)
    }

    internal fun resolveTarget(element: PsiElement?): HexpatNamedPsiNode? {
        if (element == null) return null
        if (element is HexpatNamedPsiNode) return element
        val identifier = PsiTreeUtil.getParentOfType(element, HexpatIdentifier::class.java, false)
            ?: (element as? HexpatIdentifier)
            ?: return null
        val resolved = runCatching { identifier.reference?.resolve() }.getOrNull()
        if (resolved is HexpatNamedPsiNode) return resolved
        val declaration = PsiTreeUtil.getParentOfType(identifier, HexpatNamedPsiNode::class.java, false)
            ?: return null
        val nameIdentifier = declaration.nameIdentifier ?: return null
        val identifierOffset = identifier.textOffset
        val nameRange = nameIdentifier.textRange
        return if (identifierOffset in nameRange.startOffset until nameRange.endOffset) declaration else null
    }
}
