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

import cn.enaium.hexpat.psi.HexpatMacroDefinition
import cn.enaium.treesitter.psi.Trees
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import java.util.Collections
import java.util.WeakHashMap

/**
 * File-local macro table built from `#define` directives. Macro references
 * resolve through the current file and its include/import dependency graph.
 */
object HexpatMacros {
    private data class Cache(
        val stamp: Long,
        val byName: Map<String, List<HexpatMacroDefinition>>,
    )

    private val caches: MutableMap<PsiFile, Cache> =
        Collections.synchronizedMap(WeakHashMap())

    fun definitions(file: PsiFile): Map<String, List<HexpatMacroDefinition>> {
        val stamp = file.modificationStamp
        synchronized(caches) {
            caches[file]?.takeIf { it.stamp == stamp }?.let { return it.byName }
        }
        val grouped = LinkedHashMap<String, MutableList<HexpatMacroDefinition>>()
        for (element in Trees.getDescendants(file)) {
            if (element !is HexpatMacroDefinition) continue
            val macro = element.macro ?: continue
            grouped.getOrPut(macro.name) { ArrayList() }.add(element)
        }
        val result = grouped.mapValues { it.value.toList() }
        synchronized(caches) {
            caches[file] = Cache(stamp, result)
        }
        return result
    }

    fun find(file: PsiFile, name: String): HexpatMacroDefinition? =
        definitions(file)[name]?.firstOrNull()

    fun resolve(context: PsiElement, name: String): HexpatMacroDefinition? {
        val file = context.containingFile ?: return null
        find(file, name)?.let { return it }
        for (imported in HexpatFileResolver.importedFiles(file)) {
            find(imported, name)?.let { return it }
        }
        return null
    }
}
