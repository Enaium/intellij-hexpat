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

import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatMacroDefinition
import cn.enaium.hexpat.psi.HexpatImportDeclaration
import cn.enaium.hexpat.psi.HexpatIncludeDirective
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatStringLiteral
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatFileReference
import cn.enaium.hexpat.resolve.HexpatFileResolver
import cn.enaium.hexpat.resolve.HexpatResolver
import cn.enaium.treesitter.psi.Trees
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiFile
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Reports ordinary identifiers whose reference cannot be resolved, and
 * include/import paths whose target file does not exist.
 */
class HexpatUnresolvedReferenceInspection : LocalInspectionTool() {
    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor {
        return object : PsiElementVisitor() {
            override fun visitElement(element: PsiElement) {
                when (element) {
                    is HexpatIncludeDirective -> checkInclude(element, holder)
                    is HexpatMacroDefinition -> {
                        if (element.macro == null) {
                            holder.registerProblem(
                                element,
                                "Malformed #define directive",
                                ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
                            )
                        }
                    }
                    is HexpatImportDeclaration -> checkImport(element, holder)
                    is HexpatStringLiteral -> Unit
                    is HexpatIdentifier -> checkIdentifier(element, holder)
                }
            }
        }
    }

    private fun checkInclude(element: HexpatIncludeDirective, holder: ProblemsHolder) {
        val directive = element.directive
        if (directive == null) {
            holder.registerProblem(
                element,
                "Malformed include directive",
                ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
            )
            return
        }
        val reference = element.reference ?: return
        if (reference.resolve() != null) return
        val fix = HexpatCreateFileQuickFix(element, directive.path, dotted = false)
        holder.registerProblem(
            element,
            "Cannot resolve include '${directive.path}'",
            ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
            directive.pathRange,
            fix,
        )
    }

    private fun checkImport(element: HexpatImportDeclaration, holder: ProblemsHolder) {
        val info = HexpatFileResolver.parseImport(element)
        if (info == null) {
            holder.registerProblem(
                element,
                "Malformed import directive",
                ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
            )
            return
        }
        val target = HexpatFileResolver.resolveFile(
            element,
            info.path,
            dotted = !info.pathIsString,
            relativeFirst = true,
        )
        if (target != null) return
        val range = if (info.pathRanges.isNotEmpty()) {
            TextRange(info.pathRanges.first().startOffset, info.pathRanges.last().endOffset)
        } else {
            TextRange(0, element.textLength)
        }
        val fix = HexpatCreateFileQuickFix(element, info.path, dotted = !info.pathIsString)
        holder.registerProblem(
            element,
            "Cannot resolve import '${info.path}'",
            ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
            range,
            fix,
        )
    }

    private fun checkIdentifier(identifier: HexpatIdentifier, holder: ProblemsHolder) {
        if (!HexpatResolver.isReferenceIdentifier(identifier)) return
        if (hasImportAncestor(identifier)) return
        val reference = identifier.reference ?: return
        if (reference is HexpatFileReference) return
        if (reference.resolve() != null) return
        holder.registerProblem(
            identifier,
            "Unresolved reference '${identifier.text}'",
            ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
        )
    }

    private fun hasImportAncestor(element: PsiElement): Boolean {
        var current = element.parent
        var depth = 0
        while (current != null && depth < 8) {
            if (current is HexpatImportDeclaration) return true
            if (current.hexpatNodeType() == "import_declaration") return true
            current = current.parent
            depth++
        }
        return false
    }
}

/**
 * Reports duplicate declarations in the same lexical scope.
 */
class HexpatDuplicateDeclarationInspection : LocalInspectionTool() {
    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor {
        val reported = Collections.newSetFromMap(IdentityHashMap<PsiElement, Boolean>())
        return object : PsiElementVisitor() {
            override fun visitElement(element: PsiElement) {
                if (element !is HexpatNamedPsiNode) return
                if (element.hexpatNodeType() == "namespace_declaration") return
                if (element in reported) return
                val duplicate = duplicateOf(element) ?: return
                if (duplicate == element) return
                val first = if (element.textOffset <= duplicate.textOffset) element else duplicate
                val later = if (first === element) duplicate else element
                if (!reported.add(later)) return
                if (later.textOffset < first.textOffset) return
                holder.registerProblem(
                    later,
                    "Duplicate declaration '${later.name}'",
                    ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
                    HexpatRemoveDuplicateQuickFix(later),
                )
            }
        }
    }

    private fun duplicateOf(element: HexpatNamedPsiNode): HexpatNamedPsiNode? {
        val name = element.name ?: return null
        val scope = HexpatResolver.owningScope(element) ?: return null
        val candidates = Trees.getDescendants(scope)
            .filterIsInstance<HexpatNamedPsiNode>()
            .filter { it !== element && it.name == name && HexpatResolver.owningScope(it) == scope }
        return candidates.minByOrNull { it.textOffset }
    }
}

/**
 * Pure helper used by tests and inspections to compute duplicate declarations
 * without requiring a live inspection manager.
 */
object HexpatDuplicateDeclarations {
    fun find(file: PsiFile): List<HexpatNamedPsiNode> {
        val groups = LinkedHashMap<Pair<PsiElement?, String>, MutableList<HexpatNamedPsiNode>>()
        for (declaration in Trees.getDescendants(file).filterIsInstance<HexpatNamedPsiNode>()) {
            if (declaration.hexpatNodeType() == "namespace_declaration") continue
            val name = declaration.name ?: continue
            val scope = HexpatResolver.owningScope(declaration) ?: declaration.parent
            groups.getOrPut(scope to name) { ArrayList() }.add(declaration)
        }
        val duplicates = ArrayList<HexpatNamedPsiNode>()
        for (group in groups.values) {
            if (group.size < 2) continue
            val sorted = group.sortedBy { it.textOffset }
            duplicates.addAll(sorted.drop(1))
        }
        return duplicates
    }
}
