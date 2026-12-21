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
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate.Result as EnterResult
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegateAdapter
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.actionSystem.EditorActionHandler
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.codeStyle.CodeStyleSettingsManager

/**
 * Handles Enter indentation and doc comment continuation for hexpat files.
 */
@Suppress("DEPRECATION")
class HexpatEnterHandler : EnterHandlerDelegateAdapter() {
    override fun preprocessEnter(
        file: PsiFile,
        editor: Editor,
        caretOffset: Ref<Int>,
        refOffset: Ref<Int>,
        dataContext: DataContext,
        defaultEnterHandler: EditorActionHandler?,
    ): EnterResult {
        if (file.language != HexpatLanguage) return EnterResult.Continue
        return EnterResult.Continue
    }

    override fun postProcessEnter(
        file: PsiFile,
        editor: Editor,
        dataContext: DataContext,
    ): EnterResult {
        if (file.language != HexpatLanguage) return EnterResult.Continue
        val document = editor.document
        if (!document.isWritable) return EnterResult.Continue
        val caret = editor.caretModel.offset
        val lineStart = lineStart(document.charsSequence, caret)
        val prefix = document.charsSequence.subSequence(lineStart, caret).toString()
        if (prefix.isNotEmpty() && prefix.any { !it.isWhitespace() }) return EnterResult.Continue

        val project = file.project
        val indentSize = runCatching {
            CodeStyleSettingsManager.getInstance(project)
                .currentSettings
                .getIndentOptionsByFile(file)
                .INDENT_SIZE
        }.getOrNull()
        val desired = HexpatIndentation.forNewLine(
            document = document,
            caretOffset = caret,
            indentSize = HexpatIndentation.indentSize(indentSize),
        ) ?: return EnterResult.Continue

        val replacement = desired.fullPrefix
        if (prefix != replacement) {
            document.replaceString(lineStart, caret, replacement)
            editor.caretModel.moveToOffset(lineStart + replacement.length)
        }
        try {
            PsiDocumentManager.getInstance(project).commitDocument(document)
        } catch (_: Exception) {
        }
        return EnterResult.DefaultSkipIndent
    }

    private fun lineStart(text: CharSequence, offset: Int): Int {
        var i = offset.coerceAtMost(text.length)
        while (i > 0 && text[i - 1] != '\n') i--
        return i
    }
}
