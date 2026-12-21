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

import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatNamespaceDeclaration
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.stub.HexpatNamedStub
import cn.enaium.hexpat.stub.HexpatSymbolIndex
import cn.enaium.treesitter.psi.Trees
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.IndexNotReadyException
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.psi.PsiFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.stubs.PsiFileStub
import com.intellij.psi.stubs.StubIndex
import java.util.Collections
import java.util.WeakHashMap

/**
 * Finds declarations exported by included/imported files.
 *
 * Files inside the project are queried through [HexpatSymbolIndex]. Files
 * outside project content (for example ImHex's bundled `includes/hex`,
 * `includes/std`, and `includes/type` libraries) are not part of the project's
 * stub index, so they are read from PSI and cached by file content stamp. If
 * stub indexes are unavailable (during dumb mode or in lightweight tests), all
 * files use the PSI cache.
 */
object HexpatSymbols {
    private data class ExportCache(
        val modificationStamp: Long,
        val textLength: Int,
        val byName: Map<String, List<HexpatNamedPsiNode>>,
    )

    private val exportCaches: MutableMap<PsiFile, ExportCache> =
        Collections.synchronizedMap(WeakHashMap())

    fun findVisible(project: Project, name: String, files: List<PsiFile>): List<HexpatNamedPsiNode> {
        if (files.isEmpty()) return emptyList()

        val projectFiles = files.filter { isProjectContentFile(project, it) }
        val indexedCandidates = if (projectFiles.isEmpty()) {
            emptyList()
        } else {
            indexedCandidates(project, name, projectFiles)
        }
        val indexedByFile = indexedCandidates
            ?.filter { matchesName(it, name) }
            ?.groupBy { it.containingFile }

        val result = ArrayList<HexpatNamedPsiNode>()
        for (file in files) {
            if (indexedByFile != null && file in projectFiles) {
                result.addAll(indexedByFile[file].orEmpty())
            } else {
                result.addAll(psiExports(file, name))
            }
        }
        return result
    }

    fun isVisibleExport(declaration: HexpatNamedPsiNode): Boolean {
        val stub = declaration.greenStub
        if (stub != null) {
            val parent = stub.parentStub ?: return false
            if (parent is PsiFileStub<*>) return true
            return parent is HexpatNamedStub && parent.declarationNodeType == "namespace_declaration"
        }
        val scope = HexpatResolver.owningScope(declaration)
        if (scope == null) {
            val parent = declaration.parent ?: return false
            return parent is PsiFile || parent.hexpatNodeType() == "program"
        }
        val scopeType = scope.hexpatNodeType()
        if (scopeType == "program") return true
        return scopeType == "block" && scope.parent?.hexpatNodeType() == "namespace_declaration"
    }

    fun matchesName(declaration: HexpatNamedPsiNode, name: String): Boolean {
        if (declaration.name == name) return true
        if (declaration.hexpatNodeType() != "namespace_declaration") return false
        val qualified = (declaration as? HexpatNamespaceDeclaration)?.qualifiedName() ?: return false
        return qualified.split("::").any { it == name }
    }

    private fun psiExports(file: PsiFile, name: String): List<HexpatNamedPsiNode> {
        val stamp = file.modificationStamp
        val length = file.textLength
        val cached = synchronized(exportCaches) {
            exportCaches[file]?.takeIf { it.modificationStamp == stamp && it.textLength == length }
        }
        val exports = cached?.byName ?: buildExports(file).also { computed ->
            synchronized(exportCaches) {
                exportCaches[file] = ExportCache(stamp, length, computed)
            }
        }
        return exports[name].orEmpty()
    }

    private fun buildExports(file: PsiFile): Map<String, List<HexpatNamedPsiNode>> {
        val byName = LinkedHashMap<String, MutableList<HexpatNamedPsiNode>>()
        for (element in Trees.getDescendants(file)) {
            if (element !is HexpatNamedPsiNode || !isVisibleExport(element)) continue
            val keys = LinkedHashSet<String>()
            element.name?.let(keys::add)
            if (element.hexpatNodeType() == "namespace_declaration") {
                (element as? HexpatNamespaceDeclaration)?.qualifiedName()
                    ?.split("::")
                    ?.forEach { segment -> if (segment.isNotEmpty()) keys.add(segment) }
            }
            for (key in keys) {
                byName.getOrPut(key) { ArrayList() }.add(element)
            }
        }
        return byName.mapValues { it.value.toList() }
    }

    private fun isProjectContentFile(project: Project, file: PsiFile): Boolean {
        val virtualFile = file.viewProvider.virtualFile
        return try {
            ProjectFileIndex.getInstance(project).isInContent(virtualFile)
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun indexedCandidates(
        project: Project,
        name: String,
        files: List<PsiFile>,
    ): List<HexpatNamedPsiNode>? {
        if (files.isEmpty()) return emptyList()
        return try {
            val virtualFiles = files.mapNotNull { it.viewProvider.virtualFile }
            if (virtualFiles.isEmpty()) return null
            val scope = GlobalSearchScope.filesScope(project, virtualFiles)
            StubIndex.getElements(
                HexpatSymbolIndex.KEY,
                name,
                project,
                scope,
                HexpatNamedPsiNode::class.java,
            ).filterIsInstance<HexpatNamedPsiNode>()
        } catch (e: IndexNotReadyException) {
            null
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            // Lightweight test applications have no stub index service.
            null
        }
    }
}
