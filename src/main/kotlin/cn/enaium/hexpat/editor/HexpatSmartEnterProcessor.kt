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
import com.intellij.codeInsight.editorActions.smartEnter.SmartEnterProcessor
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile

/**
 * Completes the current statement with a missing semicolon for Smart Enter /
 * Complete Current Statement (Ctrl+Shift+Enter), for example:
 *
 * ```
 * u32 magic = 0x1337      -> u32 magic = 0x1337;
 * return value            -> return value;
 * struct Header { ... }   -> struct Header { ... };
 * ```
 */
class HexpatSmartEnterProcessor : SmartEnterProcessor() {
    override fun process(project: Project, editor: Editor, file: PsiFile): Boolean {
        if (file.language != HexpatLanguage) return false
        val document = editor.document
        if (!document.isWritable) return false
        val caret = editor.caretModel.offset
        val insertion = HexpatEditing.findSemicolonInsertion(document.charsSequence, caret) ?: return false
        document.insertString(insertion, ";")
        editor.caretModel.moveToOffset(insertion + 1)
        return true
    }
}
