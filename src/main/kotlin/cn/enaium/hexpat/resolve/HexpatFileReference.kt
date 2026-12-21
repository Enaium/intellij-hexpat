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

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReferenceBase

/**
 * Soft reference from an include/import path to the referenced hexpat file.
 * When the target file is missing, the reference simply resolves to `null`.
 */
class HexpatFileReference(
    element: PsiElement,
    private val pathText: String,
    rangeInElement: TextRange,
    private val dotted: Boolean,
    private val relativeFirst: Boolean,
) : PsiReferenceBase<PsiElement>(element, rangeInElement, true) {
    override fun resolve(): PsiElement? =
        HexpatFileResolver.resolveFile(element, pathText, dotted, relativeFirst)

    override fun getCanonicalText(): String = pathText

    override fun handleElementRename(newElementName: String): PsiElement = element

    override fun bindToElement(element: PsiElement): PsiElement = this.element
}
