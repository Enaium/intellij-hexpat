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

import cn.enaium.hexpat.editor.HexpatEditing
import cn.enaium.hexpat.editor.HexpatLexicalState
import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatNamespaceDeclaration
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatResolver
import cn.enaium.hexpat.resolve.HexpatSymbols
import cn.enaium.hexpat.resolve.HexpatTypeInference
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace

internal enum class QualifiedKind(val separator: String) {
    MEMBER("."),
    NAMESPACE("::"),
}

internal data class QualifiedCompletionContext(
    val kind: QualifiedKind,
    val owner: PsiElement?,
    val prefix: String,
)

internal object HexpatQualifiedCompletion {
    private val QUALIFIED_TAIL = Regex("""(::|\.)\s*([A-Za-z_][A-Za-z0-9_]*)?$""")
    private val TRAILING_NAME = Regex("""([A-Za-z_][A-Za-z0-9_]*(?:::[A-Za-z_][A-Za-z0-9_]*)*)$""")

    fun detect(file: PsiFile, offset: Int): QualifiedCompletionContext? {
        val text = file.text
        if (offset !in 0..text.length) return null
        if (HexpatEditing.lexicalStateAt(text, offset) != HexpatLexicalState.CODE) return null
        val before = text.substring(0, offset)
        if (before.endsWith("...")) return null
        val match = QUALIFIED_TAIL.find(before.takeLast(256)) ?: return null
        val tailStart = offset - minOf(256, before.length)
        val separatorStart = tailStart + match.groups[1]!!.range.first
        val separator = match.groupValues[1]
        val prefix = match.groupValues[2]
        val beforeSeparator = before.substring(0, separatorStart).trimEnd()
        if (beforeSeparator.isEmpty()) return null

        val baseEnd = beforeSeparator.length
        val baseElement = file.findElementAt((baseEnd - 1).coerceAtLeast(0))
        val identifier = findIdentifier(baseElement)
        val resolved = identifier?.let {
            runCatching { HexpatResolver.resolve(it) }.getOrNull()
                ?: runCatching { HexpatResolver.lookupName(it, it.text) }.getOrNull()
        }
        val kind = if (separator == "::") QualifiedKind.NAMESPACE else QualifiedKind.MEMBER
        var owner = when (kind) {
            QualifiedKind.MEMBER -> memberOwner(identifier, resolved)
            QualifiedKind.NAMESPACE -> resolved ?: resolveQualifiedBase(file, beforeSeparator)
        }
        if (kind == QualifiedKind.NAMESPACE && owner is PsiFile) {
            val baseName = TRAILING_NAME.find(beforeSeparator)?.groupValues?.get(1)
            owner = baseName?.let { findNamespace(owner, it) } ?: owner
        }
        return QualifiedCompletionContext(kind, owner, prefix)
    }

    private fun findNamespace(file: PsiFile, name: String): PsiElement? {
        val namespaces = cn.enaium.treesitter.psi.Trees.getDescendants(file)
            .filterIsInstance<HexpatNamespaceDeclaration>()
        return namespaces.firstOrNull { declaration ->
            val qualified = declaration.qualifiedName() ?: return@firstOrNull false
            qualified == name || qualified.endsWith("::$name")
        } ?: namespaces.singleOrNull()
    }

    private fun memberOwner(identifier: HexpatIdentifier?, resolved: PsiElement?): PsiElement? {
        if (resolved == null) {
            if (identifier != null && identifier.text == "parent") {
                return HexpatTypeInference.typeNameOfExpression(identifier)
                    ?.let { HexpatResolver.resolveTypeName(identifier, it) }
            }
            return null
        }
        val typeName = HexpatTypeInference.declaredTypeName(resolved)
            ?: (resolved as? HexpatNamedPsiNode)?.takeIf {
                it.hexpatNodeType() in setOf(
                    "struct_declaration",
                    "union_declaration",
                    "enum_declaration",
                    "bitfield_declaration",
                    "using_declaration",
                )
            }?.name
            ?: return resolved
        return HexpatResolver.resolveTypeName(resolved, typeName) ?: resolved
    }

    private fun resolveQualifiedBase(file: PsiFile, expression: String): PsiElement? {
        val name = TRAILING_NAME.find(expression)?.groupValues?.get(1) ?: return null
        val endOffset = (expression.length - 1).coerceAtLeast(0)
        val leaf = file.findElementAt(endOffset)
        val context = findIdentifier(leaf) ?: return null
        val lastSegment = name.substringAfterLast("::")
        return HexpatResolver.lookupName(context, lastSegment)
            ?: HexpatResolver.resolveTypeName(context, name)
    }

    private fun findIdentifier(element: PsiElement?): HexpatIdentifier? {
        var current = element
        var depth = 0
        while (current != null && depth < 12) {
            if (current is HexpatIdentifier) return current
            if (current is PsiWhiteSpace) {
                current = current.prevSibling
                continue
            }
            val candidate = current.children.firstOrNull { it is HexpatIdentifier }
            if (candidate is HexpatIdentifier) return candidate
            current = current.parent
            depth++
        }
        return null
    }
}
