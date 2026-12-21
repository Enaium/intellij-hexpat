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
import cn.enaium.hexpat.resolve.HexpatFileResolver
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile

internal enum class PathCompletionKind(
    val separator: Char,
    val closingDelimiter: Char?,
) {
    INCLUDE_QUOTED('/', '"'),
    INCLUDE_ANGLE('/', '>'),
    IMPORT_DOTTED('.', null),
    IMPORT_STRING('/', '"'),
}

internal data class PathCompletionContext(
    val kind: PathCompletionKind,
    val query: String,
    val basePath: String,
    val queryStartOffset: Int,
    val openingDelimiterToInsert: Char? = null,
)

internal data class PathSuggestion(
    val lookupString: String,
    val directory: Boolean,
    val virtualFile: VirtualFile,
    val typeText: String,
)

/**
 * Locates include/import path sections at a caret and resolves the files and
 * directories that can complete them.
 */
internal object HexpatPathCompletion {
    fun detect(text: CharSequence, offset: Int): PathCompletionContext? {
        if (offset < 0 || offset > text.length) return null
        if (HexpatEditing.isInComment(text, offset)) return null
        val lineStart = findLineStart(text, offset)
        val lineEnd = findLineEnd(text, lineStart)
        if (offset > lineEnd) return null
        val line = text.subSequence(lineStart, lineEnd)
        val relative = offset - lineStart
        return detectInclude(line, lineStart, relative) ?: detectImport(line, lineStart, relative)
    }

    fun suggestions(file: PsiFile, context: PathCompletionContext): List<PathSuggestion> {
        val baseDirectories = resolveBaseDirectories(file, context)
        if (baseDirectories.isEmpty()) return emptyList()

        val currentFile = file.viewProvider.virtualFile
        val byLookup = LinkedHashMap<String, PathSuggestion>()
        val dottedImport = context.kind == PathCompletionKind.IMPORT_DOTTED

        for (directory in baseDirectories) {
            val children = runCatching { directory.children }.getOrNull() ?: continue
            for (child in children) {
                if (child.name.startsWith(".")) continue
                val suggestion = if (child.isDirectory) {
                    PathSuggestion(
                        lookupString = child.name,
                        directory = true,
                        virtualFile = child,
                        typeText = "folder",
                    )
                } else {
                    if (!HexpatFileResolver.isPatternFile(child)) continue
                    if (child == currentFile) continue
                    val lookupString = if (dottedImport) stripPatternExtension(child.name) else child.name
                    if (lookupString.isEmpty()) continue
                    PathSuggestion(
                        lookupString = lookupString,
                        directory = false,
                        virtualFile = child,
                        typeText = child.extension?.let { ".$it" } ?: "file",
                    )
                }
                val existing = byLookup[suggestion.lookupString]
                if (existing == null || (!existing.directory && suggestion.directory)) {
                    byLookup[suggestion.lookupString] = suggestion
                }
            }
        }

        return byLookup.values.sortedWith(
            compareBy<PathSuggestion> { if (it.directory) 0 else 1 }
                .thenBy { it.lookupString.lowercase() }
                .thenBy { it.lookupString },
        )
    }

    private fun detectInclude(
        line: CharSequence,
        lineStart: Int,
        relative: Int,
    ): PathCompletionContext? {
        var cursor = 0
        while (cursor < line.length && isHorizontalSpace(line[cursor])) cursor++
        if (cursor >= line.length || line[cursor] != '#') return null
        cursor++
        while (cursor < line.length && isHorizontalSpace(line[cursor])) cursor++
        if (!startsWith(line, "include", cursor)) return null
        cursor += "include".length
        if (cursor < line.length && isIdentifierPart(line[cursor])) return null
        val hadSeparator = cursor < line.length && isHorizontalSpace(line[cursor])
        while (cursor < line.length && isHorizontalSpace(line[cursor])) cursor++
        if (relative < cursor) return null

        if (cursor >= line.length) {
            return if (hadSeparator && relative == line.length) {
                PathCompletionContext(
                    kind = PathCompletionKind.INCLUDE_QUOTED,
                    query = "",
                    basePath = "",
                    queryStartOffset = lineStart + relative,
                    openingDelimiterToInsert = '"',
                )
            } else {
                null
            }
        }

        return when (line[cursor]) {
            '"' -> quotedPathContext(line, lineStart, cursor, relative, PathCompletionKind.INCLUDE_QUOTED)
            '<' -> quotedPathContext(line, lineStart, cursor, relative, PathCompletionKind.INCLUDE_ANGLE)
            else -> null
        }
    }

    private fun detectImport(
        line: CharSequence,
        lineStart: Int,
        relative: Int,
    ): PathCompletionContext? {
        var cursor = 0
        while (cursor < line.length && isHorizontalSpace(line[cursor])) cursor++
        if (!startsWith(line, "import", cursor)) return null
        cursor += "import".length
        if (cursor < line.length && isIdentifierPart(line[cursor])) return null
        var hadSeparator = cursor < line.length && isHorizontalSpace(line[cursor])
        while (cursor < line.length && isHorizontalSpace(line[cursor])) cursor++
        if (relative < cursor) return null

        if (cursor < line.length && line[cursor] == '*') {
            cursor++
            while (cursor < line.length && isHorizontalSpace(line[cursor])) cursor++
            if (!startsWith(line, "from", cursor)) return null
            cursor += "from".length
            if (cursor < line.length && isIdentifierPart(line[cursor])) return null
            hadSeparator = cursor < line.length && isHorizontalSpace(line[cursor])
            while (cursor < line.length && isHorizontalSpace(line[cursor])) cursor++
            if (relative < cursor) return null
        }

        val pathStart = cursor
        if (pathStart >= line.length) {
            if (!hadSeparator) return null
            return PathCompletionContext(
                kind = PathCompletionKind.IMPORT_DOTTED,
                query = "",
                basePath = "",
                queryStartOffset = lineStart + relative,
            )
        }

        if (line[pathStart] == '"') {
            return quotedPathContext(line, lineStart, pathStart, relative, PathCompletionKind.IMPORT_STRING)
        }

        val typed = line.substring(pathStart, relative)
        if (typed.isEmpty()) {
            return PathCompletionContext(
                kind = PathCompletionKind.IMPORT_DOTTED,
                query = "",
                basePath = "",
                queryStartOffset = lineStart + pathStart,
            )
        }
        if (!typed.all { it.isLetterOrDigit() || it == '_' || it == '.' }) return null

        val lastDot = typed.lastIndexOf('.')
        val basePath = if (lastDot >= 0) typed.substring(0, lastDot + 1) else ""
        val query = typed.substring(lastDot + 1)
        return PathCompletionContext(
            kind = PathCompletionKind.IMPORT_DOTTED,
            query = query,
            basePath = basePath,
            queryStartOffset = lineStart + pathStart + lastDot + 1,
        )
    }

    private fun quotedPathContext(
        line: CharSequence,
        lineStart: Int,
        delimiterIndex: Int,
        relative: Int,
        kind: PathCompletionKind,
    ): PathCompletionContext? {
        val delimiter = line[delimiterIndex]
        val closing = if (delimiter == '<') '>' else '"'
        val contentStart = delimiterIndex + 1
        var contentEnd = contentStart
        while (contentEnd < line.length && line[contentEnd] != closing) contentEnd++
        if (relative < contentStart || relative > contentEnd) return null

        val typed = line.substring(contentStart, relative).replace('\\', '/')
        val lastSeparator = typed.lastIndexOf('/')
        val query = typed.substring(lastSeparator + 1)
        val basePath = typed.substring(0, lastSeparator + 1)
        return PathCompletionContext(
            kind = kind,
            query = query,
            basePath = basePath,
            queryStartOffset = lineStart + contentStart + lastSeparator + 1,
        )
    }

    private fun resolveBaseDirectories(file: PsiFile, context: PathCompletionContext): List<VirtualFile> {
        val rawBase = context.basePath.replace('\\', '/')
        if (rawBase.startsWith("/") || HexpatFileResolver.WINDOWS_ABSOLUTE.matches(rawBase)) {
            val path = if (rawBase.length > 1) rawBase.trimEnd('/') else rawBase
            val absolute = runCatching {
                LocalFileSystem.getInstance().findFileByPath(path)
            }.getOrNull()
            return if (absolute != null && absolute.isDirectory) listOf(absolute) else emptyList()
        }

        val relative = if (context.kind == PathCompletionKind.IMPORT_DOTTED) {
            rawBase.trimEnd('.')
                .split('.')
                .filter { it.isNotEmpty() }
                .joinToString("/")
        } else {
            rawBase.trim('/')
        }

        val result = LinkedHashSet<VirtualFile>()
        for (root in rootsFor(file, context)) {
            resolveRelativeDirectory(root, relative)?.let(result::add)
        }
        return result.toList()
    }

    private fun rootsFor(file: PsiFile, context: PathCompletionContext): List<VirtualFile> {
        val virtualFile = file.viewProvider.virtualFile
        val ancestors = HexpatFileResolver.ancestorDirectories(virtualFile.parent)
        val searchDirectories = HexpatFileResolver.searchDirectories(file.project)
        val relativeRequested = context.basePath.startsWith("./") ||
            context.basePath.startsWith("../") ||
            context.basePath == "." ||
            context.basePath == ".."
        val result = LinkedHashSet<VirtualFile>()
        if (context.kind == PathCompletionKind.INCLUDE_ANGLE && !relativeRequested) {
            result.addAll(searchDirectories)
            result.addAll(ancestors)
        } else {
            result.addAll(ancestors)
            result.addAll(searchDirectories)
        }
        return result.toList()
    }

    private fun resolveRelativeDirectory(root: VirtualFile, relative: String): VirtualFile? {
        if (!root.isDirectory) return null
        var current = root
        if (relative.isNotEmpty()) {
            for (part in relative.split('/')) {
                when (part) {
                    "", "." -> continue
                    ".." -> current = current.parent ?: return null
                    else -> current = current.findChild(part) ?: return null
                }
            }
        }
        return current.takeIf { it.isDirectory }
    }

    private fun stripPatternExtension(fileName: String): String {
        val extension = HexpatFileResolver.KNOWN_EXTENSIONS.firstOrNull {
            fileName.endsWith(it, ignoreCase = true)
        } ?: return fileName
        return fileName.dropLast(extension.length)
    }

    private fun findLineStart(text: CharSequence, offset: Int): Int {
        var index = offset.coerceAtMost(text.length)
        while (index > 0 && text[index - 1] != '\n') index--
        return index
    }

    private fun findLineEnd(text: CharSequence, lineStart: Int): Int {
        var index = lineStart
        while (index < text.length && text[index] != '\n') index++
        if (index > lineStart && text[index - 1] == '\r') index--
        return index
    }

    private fun startsWith(text: CharSequence, prefix: String, start: Int): Boolean {
        if (start + prefix.length > text.length) return false
        for (index in prefix.indices) {
            if (text[start + index] != prefix[index]) return false
        }
        return true
    }

    private fun isHorizontalSpace(char: Char): Boolean = char == ' ' || char == '\t'

    private fun isIdentifierPart(char: Char): Boolean = char.isLetterOrDigit() || char == '_'
}
