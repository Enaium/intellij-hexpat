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

import cn.enaium.hexpat.psi.HexpatImportDeclaration
import cn.enaium.hexpat.psi.HexpatIncludeDirective
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.psi.Trees
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ContentIterator
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import java.util.Collections
import java.util.WeakHashMap

/**
 * Resolves `#include` directives and `import` statements, tracks the file
 * dependency graph, and exposes parsed import bindings for symbol resolution.
 */
object HexpatFileResolver {
    internal val KNOWN_EXTENSIONS = listOf(".hexpat", ".pat", ".hexinc")
    private val INCLUDE_DIR_NAMES = listOf("includes", "include", "patterns", "pattern")
    internal val WINDOWS_ABSOLUTE = Regex("^[A-Za-z]:/.*")
    private val IMPORT_PATTERN = Regex(
        """^\s*import\s+(?:(\*)\s+from\s+)?("(?:[^"\\]|\\.)*"|[^\s;]+)(?:\s+as\s+([A-Za-z_][A-Za-z0-9_]*(?:::[A-Za-z_][A-Za-z0-9_]*)*))?\s*;?\s*$""",
    )

    data class IncludeDirective(
        val path: String,
        val pathRange: TextRange,
        val angle: Boolean,
    )

    data class ImportInfo(
        val path: String,
        val pathSegments: List<String>,
        val alias: String?,
        val wildcard: Boolean,
        val pathIsString: Boolean,
        val pathRanges: List<TextRange>,
        val aliasRange: TextRange?,
    )

    data class ImportBinding(
        val keySegments: List<String>,
        val path: String,
        val pathIsString: Boolean,
        val wildcard: Boolean,
        val target: PsiFile?,
    )

    private data class FileDependencies(
        val stamp: Long,
        val files: List<PsiFile>,
        val bindings: List<ImportBinding>,
    )

    private val dependencyCache: MutableMap<PsiFile, FileDependencies> =
        Collections.synchronizedMap(WeakHashMap())

    fun parseIncludeDirective(text: String): IncludeDirective? {
        val hash = text.indexOf('#')
        if (hash < 0) return null
        var cursor = hash + 1
        while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        if (!text.startsWith("include", cursor)) return null
        cursor += "include".length
        while (cursor < text.length && text[cursor].isWhitespace() && text[cursor] != '\n' && text[cursor] != '\r') {
            cursor++
        }
        if (cursor >= text.length) return null
        val angle: Boolean
        val start: Int
        val end: Int
        when (text[cursor]) {
            '<' -> {
                angle = true
                start = cursor + 1
                val close = text.indexOf('>', start)
                end = if (close < 0) text.length else close
            }
            '"' -> {
                angle = false
                start = cursor + 1
                val close = text.indexOf('"', start)
                end = if (close < 0) text.length else close
            }
            else -> {
                angle = false
                start = cursor
                var stop = cursor
                while (stop < text.length && !text[stop].isWhitespace()) stop++
                end = stop
            }
        }
        if (end <= start) return null
        return IncludeDirective(text.substring(start, end), TextRange(start, end), angle)
    }

    fun parseImport(declaration: PsiElement): ImportInfo? {
        if (declaration.hexpatNodeType() != "import_declaration") return null
        val match = IMPORT_PATTERN.matchEntire(declaration.text) ?: return null
        val rawPath = match.groups[2]?.value ?: return null
        val wildcard = match.groups[1] != null
        val alias = match.groups[3]?.value
        val pathIsString = rawPath.length >= 2 && rawPath.startsWith("\"") && rawPath.endsWith("\"")
        val path = if (pathIsString) rawPath.substring(1, rawPath.length - 1) else rawPath
        val pathSegments = if (pathIsString) listOf(path) else path.split('.').filter { it.isNotEmpty() }

        val pathRanges = ArrayList<TextRange>()
        val pathGroup = match.groups[2]!!
        val rawStart = pathGroup.range.first
        if (pathIsString) {
            val start = rawStart + 1
            val end = rawStart + rawPath.length - 1
            if (end > start) pathRanges.add(TextRange(start, end))
        } else {
            var cursor = rawStart
            for (segment in path.split('.')) {
                if (segment.isNotEmpty()) pathRanges.add(TextRange(cursor, cursor + segment.length))
                cursor += segment.length + 1
            }
        }
        val aliasRange = match.groups[3]?.range?.let { TextRange(it.first, it.last + 1) }
        return ImportInfo(path, pathSegments, alias, wildcard, pathIsString, pathRanges, aliasRange)
    }

    fun importBindings(file: PsiFile): List<ImportBinding> = dependencies(file).bindings

    fun directImportedFiles(file: PsiFile): List<PsiFile> = dependencies(file).files

    fun importedFiles(file: PsiFile): List<PsiFile> {
        val result = LinkedHashSet<PsiFile>()
        val queue = ArrayDeque<PsiFile>()
        dependencies(file).files.forEach { if (it != file) queue.add(it) }
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!result.add(current)) continue
            for (next in dependencies(current).files) {
                if (next != file && next != current && next !in result) queue.add(next)
            }
        }
        return result.toList()
    }

    fun resolveFile(
        context: PsiElement,
        rawPath: String,
        dotted: Boolean,
        relativeFirst: Boolean,
    ): PsiFile? {
        val containingFile = context.containingFile ?: return null
        val project = containingFile.project
        val normalized = (if (dotted) rawPath.replace('.', '/') else rawPath)
            .trim()
            .trim('"')
            .replace('\\', '/')
        if (normalized.isEmpty()) return null
        val virtualFile = findVirtualFile(containingFile, normalized, relativeFirst) ?: return null
        return findPsiFile(project, virtualFile)
    }

    private fun dependencies(file: PsiFile): FileDependencies {
        val stamp = file.modificationStamp
        synchronized(dependencyCache) {
            dependencyCache[file]?.takeIf { it.stamp == stamp }?.let { return it }
        }
        val files = LinkedHashSet<PsiFile>()
        val bindings = ArrayList<ImportBinding>()
        for (element in Trees.getDescendants(file)) {
            when (element) {
                is HexpatIncludeDirective -> {
                    val directive = element.directive ?: continue
                    resolveFile(element, directive.path, dotted = false, relativeFirst = !directive.angle)
                        ?.takeIf { it != file }
                        ?.let(files::add)
                }
                is HexpatImportDeclaration -> {
                    val info = parseImport(element) ?: continue
                    val target = resolveFile(
                        element,
                        info.path,
                        dotted = !info.pathIsString,
                        relativeFirst = true,
                    )?.takeIf { it != file }
                    target?.let(files::add)
                    val keySegments = when {
                        info.alias != null -> info.alias.split("::").filter { it.isNotEmpty() }
                        !info.pathIsString -> info.pathSegments
                        else -> emptyList()
                    }
                    if (keySegments.isNotEmpty()) {
                        bindings.add(
                            ImportBinding(
                                keySegments = keySegments,
                                path = info.path,
                                pathIsString = info.pathIsString,
                                wildcard = info.wildcard,
                                target = target,
                            ),
                        )
                    }
                }
            }
        }
        val computed = FileDependencies(stamp, files.toList(), bindings)
        synchronized(dependencyCache) {
            dependencyCache[file] = computed
        }
        return computed
    }

    private fun findVirtualFile(
        containingFile: PsiFile,
        normalized: String,
        relativeFirst: Boolean,
    ): VirtualFile? {
        if (normalized.startsWith("/") || WINDOWS_ABSOLUTE.matches(normalized)) {
            val absolute = runCatching {
                LocalFileSystem.getInstance().findFileByPath(normalized)
            }.getOrNull()
            if (absolute != null && !absolute.isDirectory) return absolute
        }

        val project = containingFile.project
        val candidates = candidatePaths(normalized)
        val relativeDirs = ancestorDirectories(containingFile.viewProvider.virtualFile.parent)
        val includeDirs = searchDirectories(project)

        val ordered = LinkedHashSet<VirtualFile>()
        if (relativeFirst) {
            ordered.addAll(relativeDirs)
            ordered.addAll(includeDirs)
        } else {
            ordered.addAll(includeDirs)
            ordered.addAll(relativeDirs)
        }

        for (dir in ordered) {
            for (candidate in candidates) {
                val found = runCatching { dir.findFileByRelativePath(candidate) }.getOrNull() ?: continue
                if (!found.isDirectory) return found
            }
        }
        return findInProjectContent(project, candidates)
    }

    internal fun isPatternFileName(name: String): Boolean =
        KNOWN_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) }

    internal fun isPatternFile(file: VirtualFile): Boolean =
        !file.isDirectory && isPatternFileName(file.name)

    internal fun candidatePaths(normalized: String): List<String> {
        val path = normalized.removePrefix("./")
        if (path.isEmpty()) return emptyList()
        val result = LinkedHashSet<String>()
        result.add(path)
        if (KNOWN_EXTENSIONS.none { path.endsWith(it, ignoreCase = true) }) {
            for (extension in KNOWN_EXTENSIONS) {
                result.add(path + extension)
            }
        }
        return result.toList()
    }

    internal fun ancestorDirectories(start: VirtualFile?): List<VirtualFile> {
        if (start == null) return emptyList()
        val result = LinkedHashSet<VirtualFile>()
        var current: VirtualFile? = start
        var depth = 0
        while (current != null && depth < 16) {
            result.add(current)
            current = current.parent
            depth++
        }
        return result.toList()
    }

    internal fun searchDirectories(project: Project): List<VirtualFile> {
        val roots = LinkedHashSet<VirtualFile>()
        try {
            roots.addAll(ProjectRootManager.getInstance(project).contentRoots)
        } catch (_: Exception) {
        }
        val result = LinkedHashSet<VirtualFile>()
        for (root in roots) {
            result.add(root)
            for (name in INCLUDE_DIR_NAMES) {
                val child = runCatching { root.findChild(name) }.getOrNull()
                if (child != null && child.isDirectory) result.add(child)
            }
        }
        result.addAll(HexpatLibraryPaths.includeDirectories())
        return result.toList()
    }

    private fun findInProjectContent(project: Project, candidates: List<String>): VirtualFile? {
        val index = runCatching { ProjectFileIndex.getInstance(project) }.getOrNull() ?: return null
        var found: VirtualFile? = null
        try {
            index.iterateContent(ContentIterator { file ->
                if (found != null) return@ContentIterator false
                if (file.isDirectory) return@ContentIterator true
                val path = file.path.replace('\\', '/')
                if (candidates.any { candidate -> path == candidate || path.endsWith("/$candidate") }) {
                    found = file
                    false
                } else {
                    true
                }
            })
        } catch (_: Exception) {
        }
        return found
    }

    private fun findPsiFile(project: Project, virtualFile: VirtualFile): PsiFile? {
        val manager = runCatching { PsiManager.getInstance(project) }.getOrNull() ?: return null
        return manager.findFile(virtualFile)
    }
}
