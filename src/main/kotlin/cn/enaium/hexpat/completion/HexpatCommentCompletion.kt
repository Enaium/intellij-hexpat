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

package cn.enaium.hexpat.completion

import cn.enaium.hexpat.HexpatLanguage
import cn.enaium.hexpat.editor.HexpatEditing
import com.intellij.codeInsight.completion.CompletionConfidence
import com.intellij.lang.WordCompletionElementFilter
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType
import com.intellij.util.ThreeState

/**
 * Skips automatic completion popup inside line and block comments.
 */
class HexpatCompletionConfidence : CompletionConfidence() {
    override fun shouldSkipAutopopup(
        contextElement: PsiElement,
        psiFile: PsiFile,
        offset: Int,
    ): ThreeState {
        if (psiFile.language != HexpatLanguage) return ThreeState.UNSURE
        return if (HexpatEditing.isInComment(psiFile.text, offset)) {
            ThreeState.YES
        } else {
            ThreeState.UNSURE
        }
    }
}

/**
 * The platform enables word completion for comment tokens by default. Disable
 * it for hexpat comments so comments do not show a completion popup.
 */
class HexpatWordCompletionFilter : WordCompletionElementFilter {
    override fun isWordCompletionEnabledIn(element: IElementType): Boolean = false

    override fun isWordCompletionInDumbModeEnabled(): Boolean = false
}
