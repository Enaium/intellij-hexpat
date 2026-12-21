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

package cn.enaium.hexpat.psi

import cn.enaium.hexpat.resolve.HexpatFileReference
import cn.enaium.hexpat.resolve.HexpatFileResolver
import cn.enaium.treesitter.psi.TreeSitterPsiLeafNode
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiReference
import com.intellij.psi.tree.IElementType

/**
 * Leaf PSI for a `#include` directive. Resolves the included path to the target
 * [com.intellij.psi.PsiFile].
 */
class HexpatIncludeDirective(type: IElementType, text: CharSequence) : TreeSitterPsiLeafNode(type, text) {
    val directive: HexpatFileResolver.IncludeDirective? by lazy(LazyThreadSafetyMode.NONE) {
        HexpatFileResolver.parseIncludeDirective(text.toString())
    }

    override fun getReference(): PsiReference? {
        val parsed = directive ?: return null
        return HexpatFileReference(
            element = this,
            pathText = parsed.path,
            rangeInElement = parsed.pathRange,
            dotted = false,
            relativeFirst = !parsed.angle,
        )
    }

    override fun getReferences(): Array<PsiReference> =
        getReference()?.let { arrayOf(it) } ?: PsiReference.EMPTY_ARRAY
}

/**
 * Leaf PSI for string literals. String arguments of `import` declarations carry a
 * file reference over the string contents (without quotes).
 */
class HexpatStringLiteral(type: IElementType, text: CharSequence) : TreeSitterPsiLeafNode(type, text) {
    override fun getReference(): PsiReference? {
        val parent = parent ?: return null
        if (parent.hexpatNodeType() != "import_declaration") return null
        val info = HexpatFileResolver.parseImport(parent) ?: return null
        if (!info.pathIsString) return null
        val start = if (textLength >= 2 && text.first() == '"') 1 else 0
        val end = if (textLength >= 2 && text.last() == '"') textLength - 1 else textLength
        if (end <= start) return null
        return HexpatFileReference(
            element = this,
            pathText = info.path,
            rangeInElement = TextRange(start, end),
            dotted = false,
            relativeFirst = true,
        )
    }

    override fun getReferences(): Array<PsiReference> =
        getReference()?.let { arrayOf(it) } ?: PsiReference.EMPTY_ARRAY
}

/**
 * Parsed `#define` directive metadata. The tree-sitter grammar treats the
 * whole directive as one token, so macro names/parameters are extracted here
 * for completion, highlighting, and resolution.
 */
data class HexpatMacroInfo(
    val name: String,
    val nameRange: TextRange,
    val parameters: List<String>?,
    val body: String,
)

fun parseHexpatMacroDefinition(text: CharSequence): HexpatMacroInfo? {
    val match = Regex("""^\s*#\s*define\s+([A-Za-z_][A-Za-z0-9_]*)(?:\(([^)]*)\))?(?:\s+(.*))?$""")
        .matchEntire(text.toString()) ?: return null
    val name = match.groups[1]?.value ?: return null
    val nameStart = match.groups[1]!!.range.first
    val parameters = match.groups[2]?.value?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.takeIf { match.groups[2] != null }
    val body = match.groups[3]?.value?.trim().orEmpty()
    return HexpatMacroInfo(name, TextRange(nameStart, nameStart + name.length), parameters, body)
}

class HexpatMacroDefinition(type: IElementType, text: CharSequence) : TreeSitterPsiLeafNode(type, text) {
    val macro: HexpatMacroInfo? by lazy(LazyThreadSafetyMode.NONE) {
        parseHexpatMacroDefinition(text)
    }
}
