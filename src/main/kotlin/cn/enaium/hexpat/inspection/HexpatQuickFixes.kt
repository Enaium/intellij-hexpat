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

package cn.enaium.hexpat.inspection

import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatFileResolver
import cn.enaium.treesitter.psi.Trees
import com.intellij.codeInspection.LocalQuickFixOnPsiElement
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

/**
 * Creates a missing include/import target relative to the current file.
 */
class HexpatCreateFileQuickFix(
    element: PsiElement,
    private val rawPath: String,
    private val dotted: Boolean,
) : LocalQuickFixOnPsiElement(element) {
    override fun getText(): String = "Create file '$rawPath'"

    override fun getFamilyName(): String = "Create pattern file"

    override fun invoke(project: Project, file: PsiFile, startElement: PsiElement, endElement: PsiElement) {
        val parent = file.viewProvider.virtualFile.parent ?: return
        val relative = normalizePath(rawPath, dotted)
        if (relative.isEmpty()) return
        val segments = relative.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return
        var current: VirtualFile = parent
        for (directory in segments.dropLast(1)) {
            current = current.findChild(directory) ?: runCatching {
                current.createChildDirectory(this, directory)
            }.getOrNull() ?: return
        }
        val fileName = segments.last()
        val targetName = if (HexpatFileResolver.isPatternFileName(fileName)) fileName else "$fileName.hexpat"
        try {
            current.findChild(targetName) ?: current.createChildData(this, targetName)
        } catch (_: Exception) {
            // File creation is best-effort; the inspection will re-run after refresh.
        }
    }

    private fun normalizePath(raw: String, dotted: Boolean): String {
        val normalized = (if (dotted) raw.replace('.', '/') else raw)
            .trim()
            .trim('"')
            .replace('\\', '/')
        return normalized.removePrefix("./").trim('/')
    }
}

/**
 * Deletes a duplicate declaration reported by the duplicate inspection.
 */
class HexpatRemoveDuplicateQuickFix(element: PsiElement) : LocalQuickFixOnPsiElement(element) {
    override fun getText(): String = "Remove duplicate declaration"

    override fun getFamilyName(): String = "Remove duplicate declaration"

    override fun invoke(project: Project, file: PsiFile, startElement: PsiElement, endElement: PsiElement) {
        val type = startElement.hexpatNodeType()
        if (type == "variable_declarator" || type == "pointer_declarator") {
            val parent = startElement.parent
            if (parent?.hexpatNodeType() == "variable_declaration") {
                val declarators = Trees.getChildren(parent).filterIsInstance<HexpatNamedPsiNode>()
                if (declarators.size <= 1) {
                    parent.delete()
                    return
                }
            }
        }
        deleteWithAdjacentComma(startElement)
    }

    private fun deleteWithAdjacentComma(element: PsiElement) {
        val parent = element.parent
        if (parent != null) {
            val siblings = Trees.getChildren(parent)
            val index = siblings.indexOf(element)
            if (index >= 0) {
                val next = siblings.getOrNull(index + 1)
                val previous = siblings.getOrNull(index - 1)
                if (next?.text == ",") {
                    next.delete()
                } else if (previous?.text == ",") {
                    previous.delete()
                }
            }
        }
        element.delete()
    }
}
