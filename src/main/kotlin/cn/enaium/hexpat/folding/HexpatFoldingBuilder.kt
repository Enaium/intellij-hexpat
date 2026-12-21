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

package cn.enaium.hexpat.folding

import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.psi.Trees
import com.intellij.lang.ASTNode
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement

/**
 * Folds multiline hexpat blocks, match/enum bodies, attributes, and block
 * comments. Imports and includes remain individually visible by default.
 */
class HexpatFoldingBuilder : FoldingBuilderEx() {
    override fun buildFoldRegions(
        root: PsiElement,
        document: Document,
        quick: Boolean,
    ): Array<FoldingDescriptor> {
        val descriptors = ArrayList<FoldingDescriptor>()
        for (element in Trees.getDescendants(root)) {
            val type = element.hexpatNodeType()
            val range = element.textRange
            if (range.length == 0) continue
            val foldable = when {
                type in BLOCK_CONTAINERS -> spansMultipleLines(document, range)
                type == "attribute" -> spansMultipleLines(document, range)
                else -> false
            }
            if (!foldable) continue
            val node = element.node ?: continue
            descriptors.add(FoldingDescriptor(node, range))
        }
        addCommentFolds(root, document, descriptors)
        return descriptors.toTypedArray()
    }

    override fun getPlaceholderText(node: ASTNode): String? =
        when (node.psi?.hexpatNodeType() ?: node.hexpatNodeType()) {
            "comment" -> "/*...*/"
            else -> "{...}"
        }

    override fun isCollapsedByDefault(node: ASTNode): Boolean = false

    private fun addCommentFolds(
        root: PsiElement,
        document: Document,
        descriptors: MutableList<FoldingDescriptor>,
    ) {
        val text = document.charsSequence
        var index = 0
        while (index < text.length) {
            val c = text[index]
            if (c == '"' || c == '\'') {
                val quote = c
                index++
                while (index < text.length) {
                    val current = text[index]
                    if (current == '\\') {
                        index += 2
                        continue
                    }
                    if (current == quote || current == '\n') {
                        index++
                        break
                    }
                    index++
                }
                continue
            }
            if (c == '/' && index + 1 < text.length && text[index + 1] == '/') {
                index += 2
                while (index < text.length && text[index] != '\n') index++
                continue
            }
            if (c == '/' && index + 1 < text.length && text[index + 1] == '*') {
                val start = index
                index += 2
                while (index + 1 < text.length && !(text[index] == '*' && text[index + 1] == '/')) index++
                if (index + 1 < text.length) index += 2 else index = text.length
                val end = index
                val slice = text.subSequence(start, end)
                if (slice.contains('\n') || slice.contains('\r')) {
                    descriptors.add(FoldingDescriptor(root, start, end, null, "/*...*/"))
                }
                continue
            }
            index++
        }
    }

    private fun spansMultipleLines(document: Document, range: TextRange): Boolean {
        val start = range.startOffset.coerceIn(0, document.textLength)
        val end = range.endOffset.coerceIn(start, document.textLength)
        val text = document.charsSequence
        for (index in start until end) {
            if (text[index] == '\n' || text[index] == '\r') return true
        }
        return false
    }

    companion object {
        private val BLOCK_CONTAINERS = setOf("block", "match_body", "enum_body")
    }
}
