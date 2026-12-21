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

package cn.enaium.hexpat.editor

import cn.enaium.hexpat.HexpatLanguage
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile

/**
 * Adds language-aware typing behavior:
 * - auto-closes `()`, `[]`, `{}`, `""`, `''` (and skips over existing closers)
 * - wraps the current selection when an opener/closer is typed
 * - closes doc comment openers (slash-star-star and slash-star-bang)
 */
class HexpatTypedHandler : TypedHandlerDelegate() {
    override fun beforeCharTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile,
        fileType: FileType,
    ): Result {
        if (file.language != HexpatLanguage) return Result.CONTINUE
        val document = editor.document
        if (!document.isWritable) return Result.CONTINUE

        val selectionModel = editor.selectionModel
        if (selectionModel.hasSelection()) {
            val wrapped = HexpatEditing.wrapSelection(
                document,
                selectionModel.selectionStart,
                selectionModel.selectionEnd,
                c,
            )
            if (wrapped != null) {
                selectionModel.setSelection(wrapped.first, wrapped.second)
                return Result.STOP
            }
            return Result.CONTINUE
        }

        val offset = editor.caretModel.offset
        return when (HexpatEditing.handleBeforeCharTyped(document, offset, c)) {
            BeforeTypedResult.SKIP_OVER -> {
                editor.caretModel.moveToOffset(offset + 1)
                Result.STOP
            }
            BeforeTypedResult.CONTINUE -> Result.CONTINUE
        }
    }

    override fun charTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile,
    ): Result {
        if (file.language != HexpatLanguage) return Result.CONTINUE
        val document = editor.document
        if (!document.isWritable) return Result.CONTINUE
        val offset = editor.caretModel.offset
        if (HexpatEditing.maybeInsertDocCommentCloser(document, offset)) {
            return Result.STOP
        }
        return Result.CONTINUE
    }
}
