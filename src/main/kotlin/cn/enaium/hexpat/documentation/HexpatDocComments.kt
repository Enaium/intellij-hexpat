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

package cn.enaium.hexpat.documentation

import cn.enaium.hexpat.psi.HexpatNamespaceDeclaration
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.psi.Trees
import com.intellij.psi.PsiElement

internal data class HexpatDocTag(
    val name: String,
    val subject: String?,
    val description: String,
)

internal object HexpatDocComments {
    private val TAG_PATTERN = Regex("^@([A-Za-z_][A-Za-z0-9_]*)(?:\\s+(.*))?$")
    private val SUBJECT_PATTERN = Regex("^(\\[[^\\]]*\\]|[^\\s]+)\\s*(.*)$")
    private val WHITESPACE = Regex("\\s+")

    /**
     * Finds the doc block comment (two-asterisk or exclamation-mark form)
     * immediately before [declaration], ignoring whitespace between the
     * comment and declaration.
     */
    fun extractDocComment(declaration: PsiElement): String? {
        val file = declaration.containingFile ?: return null
        val text = file.text
        val start = declaration.textRange.startOffset
        if (start <= 0 || start > text.length) return null
        var end = start
        while (end > 0 && text[end - 1].isWhitespace()) end--
        if (end < 4 || !text.regionMatches(end - 2, "*/", 0, 2)) return null
        val open = text.lastIndexOf("/*", end - 2)
        if (open < 0) return null
        val raw = text.substring(open, end)
        if (raw == "/**/" || !raw.endsWith("*/")) return null
        if (!raw.startsWith("/**") && !raw.startsWith("/*!")) return null
        return raw
    }

    fun parseComment(raw: String): Pair<List<String>, List<HexpatDocTag>> {
        val body = raw
            .removePrefix("/**")
            .removePrefix("/*!")
            .removeSuffix("*/")
        val rawLines = body.lines()
        val nonBlank = rawLines.filter { it.isNotBlank() }
        val indent = nonBlank.minOfOrNull { line ->
            line.indexOfFirst { !it.isWhitespace() }
        } ?: 0
        val lines = rawLines.map { line ->
            val withoutIndent = if (line.length >= indent) line.substring(indent) else line.trimStart()
            val trimmedStart = withoutIndent.trimStart()
            if (trimmedStart.startsWith("*")) {
                trimmedStart.substring(1).removePrefix(" ")
            } else {
                withoutIndent.trimEnd()
            }
        }.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }

        val description = mutableListOf<String>()
        val tags = mutableListOf<MutableTag>()
        var current: MutableTag? = null
        for (line in lines) {
            val trimmed = line.trim()
            val tagMatch = if (trimmed.startsWith("@")) TAG_PATTERN.matchEntire(trimmed) else null
            if (tagMatch != null) {
                val name = tagMatch.groupValues[1]
                val rest = tagMatch.groupValues.getOrElse(2) { "" }.trim()
                current = if (name == "param" || name == "tparam") {
                    val subjectMatch = SUBJECT_PATTERN.matchEntire(rest)
                    MutableTag(
                        name = name,
                        subject = subjectMatch?.groupValues?.get(1),
                        description = subjectMatch?.groupValues?.get(2)?.trim().orEmpty(),
                    )
                } else {
                    MutableTag(name = name, subject = null, description = rest)
                }
                tags.add(current)
                continue
            }
            if (current != null) {
                if (trimmed.isNotEmpty()) {
                    current.description = listOf(current.description, trimmed)
                        .filter { it.isNotEmpty() }
                        .joinToString(" ")
                }
            } else {
                description.add(line)
            }
        }
        return description to tags.map { HexpatDocTag(it.name, it.subject, it.description) }
    }

    fun renderDocumentation(declaration: HexpatNamedPsiNode): String {
        val html = StringBuilder()
        html.append("<html><body>")
        html.append(renderSignature(declaration))
        val raw = extractDocComment(declaration)
        if (raw != null) {
            val (description, tags) = parseComment(raw)
            html.append(renderDescription(description))
            html.append(renderTags(tags))
        }
        html.append("</body></html>")
        return html.toString()
    }

    fun renderQuickInfo(declaration: HexpatNamedPsiNode): String {
        val signature = renderSignature(declaration)
        val raw = extractDocComment(declaration) ?: return signature
        val (description, _) = parseComment(raw)
        val summary = description.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (summary.isEmpty()) return signature
        val short = if (summary.length > 160) summary.substring(0, 157) + "..." else summary
        return "$signature<br>${escapeHtml(short)}"
    }

    fun renderSignature(declaration: HexpatNamedPsiNode): String {
        val nodeType = declaration.hexpatNodeType()
        val displayName = if (declaration is HexpatNamespaceDeclaration) {
            declaration.qualifiedName() ?: declaration.name
        } else {
            declaration.name
        } ?: return "<code>${escapeHtml(collapse(declaration.text, 120))}</code>"
        val kind = when (nodeType) {
            "function_declaration" -> "fn"
            "struct_declaration" -> "struct"
            "union_declaration" -> "union"
            "enum_declaration" -> "enum"
            "enum_entry" -> "enum entry"
            "bitfield_declaration" -> "bitfield"
            "bitfield_field" -> "field"
            "using_declaration" -> "using"
            "namespace_declaration" -> "namespace"
            "variable_declarator", "pointer_declarator" -> "variable"
            "parameter" -> "parameter"
            "template_parameter" -> "type parameter"
            else -> nodeType?.replace('_', ' ') ?: "declaration"
        }
        val suffix = when (nodeType) {
            "function_declaration" -> childText(declaration, "parameter_list")
            "struct_declaration",
            "union_declaration",
            "bitfield_declaration",
            "using_declaration",
            -> childText(declaration, "template_parameter_list")
            else -> ""
        }
        return "<code>${escapeHtml(kind)} ${escapeHtml(displayName)}${escapeHtml(suffix)}</code>"
    }

    private fun childText(declaration: HexpatNamedPsiNode, nodeType: String): String {
        val child = Trees.getChildren(declaration)
            .firstOrNull { it.hexpatNodeType() == nodeType }
            ?: return ""
        return collapse(child.text, 120)
    }

    private fun renderDescription(lines: List<String>): String {
        val normalized = lines.joinToString("\n").trim()
        if (normalized.isEmpty()) return ""
        val paragraphs = normalized.split(Regex("\\n\\s*\\n"))
            .map { collapse(it, Int.MAX_VALUE) }
            .filter { it.isNotEmpty() }
        return paragraphs.joinToString("") { "<p>${renderInline(it)}</p>" }
    }

    private fun renderTags(tags: List<HexpatDocTag>): String {
        if (tags.isEmpty()) return ""
        val html = StringBuilder()
        val parameters = tags.filter { it.name == "param" || it.name == "tparam" }
        if (parameters.isNotEmpty()) {
            html.append("<h4>Parameters</h4><dl>")
            for (tag in parameters) {
                val subject = tag.subject.orEmpty()
                html.append("<dt><code>${escapeHtml(subject)}</code></dt>")
                html.append("<dd>${renderInline(tag.description)}</dd>")
            }
            html.append("</dl>")
        }
        for (tag in tags) {
            if (tag.name == "param" || tag.name == "tparam") continue
            val label = when (tag.name) {
                "return" -> "Returns"
                "warning" -> "Warning"
                "note" -> "Note"
                "deprecated" -> "Deprecated"
                else -> "@${tag.name}"
            }
            val description = renderInline(tag.description)
            if (description.isEmpty()) {
                html.append("<p><b>${escapeHtml(label)}</b></p>")
            } else {
                html.append("<p><b>${escapeHtml(label)}:</b> $description</p>")
            }
        }
        return html.toString()
    }

    private fun renderInline(text: String): String {
        val escaped = escapeHtml(text)
        return escaped.replace(Regex("`([^`]+)`")) { match -> "<code>${match.groupValues[1]}</code>" }
    }

    private fun collapse(text: String, maxLength: Int): String {
        val collapsed = text.trim().replace(WHITESPACE, " ")
        return if (collapsed.length > maxLength) collapsed.substring(0, maxLength - 3) + "..." else collapsed
    }

    private fun escapeHtml(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private class MutableTag(
        val name: String,
        val subject: String?,
        var description: String,
    )
}
