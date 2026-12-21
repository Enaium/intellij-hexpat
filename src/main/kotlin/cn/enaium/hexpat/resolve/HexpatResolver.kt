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

import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatNamespaceDeclaration
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.treesitter.SymtabUtils
import cn.enaium.treesitter.psi.ScopeNode
import cn.enaium.treesitter.psi.Trees
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace

/**
 * Lexical and cross-file symbol resolution for hexpat PSI.
 *
 * Declarations are owned by their nearest enclosing [ScopeNode]. A scope's
 * declarations are collected without descending into nested scopes, which
 * matches the lexical boundary of blocks, functions, structs, enums, and
 * namespaces. Qualified names resolve earlier segments and then look up
 * members inside the resolved declaration. When local scopes do not resolve a
 * name, `import` bindings and declarations exported by included/imported files
 * are consulted.
 */
object HexpatResolver {
    private val DECLARATION_NAME_PARENTS = setOf(
        "function_declaration",
        "struct_declaration",
        "union_declaration",
        "enum_declaration",
        "bitfield_declaration",
        "using_declaration",
        "namespace_declaration",
        "enum_entry",
        "parameter",
        "variable_declarator",
        "pointer_declarator",
        "bitfield_field",
        "template_parameter",
    )

    private val NON_REFERENCE_NAME_PARENTS = setOf(
        "attribute_item",
        "import_declaration",
        "macro_statement",
    )

    private val QUALIFIED_NAME_PARENTS = setOf(
        "namespace_declaration",
        "attribute_item",
        "import_declaration",
    )

    private val BUILTIN_TYPE_NAMES = setOf(
        "auto", "any", "u8", "u16", "u24", "u32", "u48", "u64", "u96", "u128",
        "s8", "s16", "s24", "s32", "s48", "s64", "s96", "s128",
        "float", "double", "bool", "char", "char16", "str",
    )

    private val FIELD_CONTAINER_TYPES = setOf(
        "struct_declaration",
        "union_declaration",
        "bitfield_declaration",
    )

    fun isDeclarationName(identifier: HexpatIdentifier): Boolean {
        val parent = identifier.parent ?: return false
        val parentType = parent.hexpatNodeType() ?: return false
        if (parentType in NON_REFERENCE_NAME_PARENTS) return true
        if (parentType in DECLARATION_NAME_PARENTS) {
            val firstIdentifier = Trees.getChildren(parent).firstOrNull { it is HexpatIdentifier }
            return firstIdentifier === identifier
        }
        if (parentType == "qualified_identifier") {
            return parent.parent?.hexpatNodeType() in QUALIFIED_NAME_PARENTS
        }
        return false
    }

    fun isReferenceIdentifier(identifier: HexpatIdentifier): Boolean = !isDeclarationName(identifier)

    fun resolve(identifier: HexpatIdentifier): PsiElement? {
        if (isDeclarationName(identifier)) return null

        val parent = identifier.parent
        if (parent?.hexpatNodeType() == "qualified_identifier") {
            val segments = Trees.getChildren(parent).filterIsInstance<HexpatIdentifier>()
            val index = segments.indexOf(identifier)
            if (index >= 0) {
                resolveQualifiedLocally(segments, index)?.let { return it }
                resolveQualifiedThroughImports(identifier, segments, index)?.let { return it }
                resolveQualifiedCrossFile(identifier, segments, index)?.let { return it }
                if (index == segments.lastIndex) return globalFallback(identifier)
                return null
            }
        }

        if (isMemberProperty(identifier)) {
            resolveMemberByObjectType(identifier)?.let { return it }
            memberFieldFallback(identifier)?.let { return it }
            return resolveSimple(identifier)
        }

        resolveSimple(identifier)?.let { return it }
        resolveImportAlias(identifier)?.let { return it }
        findInImportedFiles(identifier, identifier.text)?.let { return it }
        HexpatMacros.resolve(identifier, identifier.text)?.let { return it }
        return null
    }

    fun resolveMemberByObjectType(identifier: HexpatIdentifier): HexpatNamedPsiNode? {
        val member = identifier.parent?.takeIf { it.hexpatNodeType() == "member_expression" } ?: return null
        val objectNode = objectOfMember(member) ?: return null
        val typeName = HexpatTypeInference.typeNameOfExpression(objectNode) ?: return null
        val typeDeclaration = resolveTypeName(identifier, typeName) ?: return null
        return findMember(typeDeclaration, identifier.text)
    }

    private fun objectOfMember(member: PsiElement): PsiElement? {
        val children = Trees.getChildren(member)
        val dotIndex = children.indexOfFirst { it.text == "." }
        if (dotIndex <= 0) return null
        return children.take(dotIndex).lastOrNull { it !is PsiWhiteSpace && it !is PsiComment }
    }

    fun resolveTypeName(context: PsiElement, rawTypeName: String): HexpatNamedPsiNode? {
        val name = rawTypeName.trim()
            .substringBefore('<')
            .trim()
            .removePrefix("ref ")
            .removePrefix("le ")
            .removePrefix("be ")
            .trim()
        if (name.isEmpty()) return null
        val parts = name.split("::").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.first() in BUILTIN_TYPE_NAMES) return null

        if (parts.size > 1) {
            resolveQualifiedTypeName(context, parts)?.let { return it }
        }
        var current: PsiElement? = lookupName(context, parts.first()) ?: lookupImportPath(context, parts)
        if (current == null && parts.size > 1) return null
        if (parts.size == 1) return current as? HexpatNamedPsiNode
        for (index in 1 until parts.size) {
            val owner = current ?: return null
            current = when (owner) {
                is PsiFile -> findSymbolInFile(owner, parts[index])
                else -> findMember(owner, parts[index])
            }
        }
        return current as? HexpatNamedPsiNode
    }

    private fun resolveQualifiedTypeName(
        context: PsiElement,
        parts: List<String>,
    ): HexpatNamedPsiNode? {
        val file = context.containingFile ?: return null
        val last = parts.last()
        val expectedNamespace = parts.dropLast(1).joinToString("::")
        val candidates = ArrayList<HexpatNamedPsiNode>()
        lookupName(context, last)?.let(candidates::add)
        val imported = HexpatFileResolver.importedFiles(file)
        if (imported.isNotEmpty()) {
            candidates.addAll(HexpatSymbols.findVisible(context.project, last, imported))
        }
        return candidates.firstOrNull { candidate ->
            namespacePath(candidate) == expectedNamespace
        }
    }

    private fun namespacePath(declaration: PsiElement): String {
        val segments = ArrayList<String>()
        var current = declaration.parent
        while (current != null) {
            if (current is HexpatNamespaceDeclaration) {
                val qualified = current.qualifiedName() ?: current.name
                val parts = qualified?.split("::")?.filter { it.isNotEmpty() }.orEmpty()
                if (parts.isNotEmpty()) {
                    segments.addAll(0, parts)
                }
            }
            current = current.parent
        }
        return segments.joinToString("::")
    }

    fun membersOf(owner: PsiElement): List<HexpatNamedPsiNode> {
        if (owner is PsiFile) {
            return Trees.getDescendants(owner)
                .filterIsInstance<HexpatNamedPsiNode>()
                .filter { HexpatSymbols.isVisibleExport(it) }
                .sortedBy { it.textOffset }
        }
        val target = if (owner.hexpatNodeType() == "using_declaration") {
            val typeNode = Trees.getChildren(owner).firstOrNull { it.hexpatNodeType() == "type" }
            val typeName = typeNode?.let { HexpatTypeInference.typeNameOfTypeNode(it) } ?: return emptyList()
            resolveTypeName(owner, typeName) ?: return emptyList()
        } else {
            owner
        }
        val result = ArrayList<HexpatNamedPsiNode>()
        val seen = HashSet<PsiElement>()
        for (element in Trees.getDescendants(target)) {
            if (element === target || element !is HexpatNamedPsiNode) continue
            if (!seen.add(element)) continue
            val scope = owningScope(element)
            if (scope === target || scope?.parent === target) {
                if (element.hexpatNodeType() != "parameter" && element.hexpatNodeType() != "template_parameter") {
                    result.add(element)
                }
            }
        }
        return result.sortedBy { it.textOffset }
    }

    fun lookupName(context: PsiElement, name: String): HexpatNamedPsiNode? {
        lookupSimple(context, name)?.let { return it }
        val file = context.containingFile ?: return null
        val matches = ArrayList<HexpatNamedPsiNode>()
        collectAllDeclarations(file, name, matches)
        return pick(matches, context.textOffset)
    }

    private fun lookupSimple(context: PsiElement, name: String): HexpatNamedPsiNode? {
        val offset = context.textOffset
        var scope = SymtabUtils.getContextFor(context)
        while (scope != null) {
            val matches = ArrayList<HexpatNamedPsiNode>()
            collectOwnedDeclarations(scope, name, matches)
            pick(matches, offset)?.let { return it }
            scope = scope.context
        }
        val file = context.containingFile ?: return null
        return findInImportedFiles(file, name)
    }

    private fun lookupImportPath(context: PsiElement, parts: List<String>): PsiElement? {
        val file = context.containingFile ?: return null
        for (binding in HexpatFileResolver.importBindings(file)) {
            val key = binding.keySegments
            if (key.isEmpty() || key.size > parts.size) continue
            if (key.indices.any { parts[it] != key[it] }) continue
            var current: PsiElement = binding.target ?: continue
            var resolved = true
            for (index in key.size until parts.size) {
                val next = when (current) {
                    is PsiFile -> findSymbolInFile(current, parts[index])
                    else -> findMember(current, parts[index])
                }
                if (next == null) {
                    resolved = false
                    break
                }
                current = next
            }
            if (resolved) return current
        }
        return null
    }

    private fun findInImportedFiles(file: PsiFile, name: String): HexpatNamedPsiNode? {
        val imported = HexpatFileResolver.importedFiles(file)
        if (imported.isEmpty()) return null
        val candidates = HexpatSymbols.findVisible(file.project, name, imported)
        if (candidates.isEmpty()) return null
        val order = HashMap<PsiFile, Int>(imported.size)
        imported.forEachIndexed { index, importedFile -> order.putIfAbsent(importedFile, index) }
        return candidates.minByOrNull { order[it.containingFile] ?: Int.MAX_VALUE }
    }

    fun resolveInScope(scope: ScopeNode, name: String?): PsiElement? {
        if (name == null) return null
        val matches = ArrayList<HexpatNamedPsiNode>()
        collectOwnedDeclarations(scope, name, matches)
        return pick(matches, Int.MAX_VALUE)
    }

    fun owningScope(declaration: PsiElement): ScopeNode? {
        var current = declaration.parent
        while (current != null && current !is PsiFile) {
            if (current is ScopeNode) return current
            current = current.parent
        }
        return null
    }

    private fun resolveQualifiedLocally(segments: List<HexpatIdentifier>, index: Int): HexpatNamedPsiNode? {
        var declaration: HexpatNamedPsiNode? = null
        for (i in 0..index) {
            val segment = segments[i]
            val previous = declaration
            val resolved = if (previous == null) {
                resolveSimple(segment)
            } else {
                findMember(previous, segment.text) ?: resolveSimple(segment)
            }
            if (resolved == null) return null
            declaration = resolved
        }
        return declaration
    }

    private fun resolveQualifiedThroughImports(
        identifier: HexpatIdentifier,
        segments: List<HexpatIdentifier>,
        index: Int,
    ): PsiElement? {
        val file = identifier.containingFile ?: return null
        for (binding in HexpatFileResolver.importBindings(file)) {
            val key = binding.keySegments
            if (key.isEmpty() || key.size > segments.size) continue
            var matches = true
            for (i in key.indices) {
                if (segments[i].text != key[i]) {
                    matches = false
                    break
                }
            }
            if (!matches) continue
            val target = binding.target ?: continue
            if (index < key.size) return target
            var current: PsiElement? = target
            for (i in key.size..index) {
                val owner = current ?: break
                current = resolveMemberInTarget(owner, segments[i].text)
            }
            if (current != null && current !is PsiFile) return current
        }
        return null
    }

    private fun resolveMemberInTarget(owner: PsiElement, name: String): PsiElement? = when (owner) {
        is PsiFile -> findSymbolInFile(owner, name)
        else -> findMember(owner, name) ?: owner.containingFile?.let { findSymbolInFile(it, name) }
    }

    private fun resolveQualifiedCrossFile(
        identifier: HexpatIdentifier,
        segments: List<HexpatIdentifier>,
        index: Int,
    ): PsiElement? {
        val file = identifier.containingFile ?: return null
        val imported = HexpatFileResolver.importedFiles(file)
        if (imported.isEmpty()) return null

        val namespaceMatch = matchNamespacePrefix(identifier.project, imported, segments, index)
        if (namespaceMatch != null) {
            var current: List<PsiElement> = namespaceMatch.owners
            if (namespaceMatch.consumed > index) return current.firstOrNull()
            for (position in namespaceMatch.consumed..index) {
                val name = segments[position].text
                val next = ArrayList<PsiElement>()
                for (owner in current) {
                    val member = if (owner is PsiFile) {
                        findSymbolInFile(owner, name)
                    } else {
                        findMember(owner, name)
                    } ?: continue
                    if (next.none { it == member }) next.add(member)
                }
                if (next.isEmpty()) {
                    val direct = findInImportedFiles(identifier, name) ?: return null
                    current = listOf(direct)
                } else {
                    current = next
                }
            }
            return current.firstOrNull()
        }

        var current: PsiElement = findInImportedFiles(identifier, segments[0].text) ?: return null
        if (index == 0) return current
        for (position in 1..index) {
            val owner = current
            val name = segments[position].text
            current = when (owner) {
                is PsiFile -> findSymbolInFile(owner, name)
                else -> findMember(owner, name) ?: findInImportedFiles(identifier, name)
            } ?: return null
        }
        return current
    }

    private data class NamespacePrefixMatch(
        val owners: List<PsiElement>,
        val consumed: Int,
    )

    private fun matchNamespacePrefix(
        project: Project,
        imported: List<PsiFile>,
        segments: List<HexpatIdentifier>,
        index: Int,
    ): NamespacePrefixMatch? {
        val candidates = HexpatSymbols.findVisible(project, segments[0].text, imported)
        var bestConsumed = 0
        val owners = ArrayList<PsiElement>()
        for (candidate in candidates) {
            if (candidate.hexpatNodeType() != "namespace_declaration") continue
            val qualified = (candidate as? HexpatNamespaceDeclaration)?.qualifiedName() ?: candidate.name ?: continue
            val parts = qualified.split("::").filter { it.isNotEmpty() }
            if (parts.isEmpty() || parts.size > index + 1) continue
            var matches = true
            for (partIndex in parts.indices) {
                if (segments[partIndex].text != parts[partIndex]) {
                    matches = false
                    break
                }
            }
            if (!matches) continue
            if (parts.size > bestConsumed) {
                bestConsumed = parts.size
                owners.clear()
                owners.add(candidate)
            } else if (parts.size == bestConsumed && owners.none { it == candidate }) {
                owners.add(candidate)
            }
        }
        if (bestConsumed == 0) return null
        return NamespacePrefixMatch(owners.toList(), bestConsumed)
    }

    private fun resolveImportAlias(identifier: HexpatIdentifier): PsiElement? {
        val file = identifier.containingFile ?: return null
        val name = identifier.text
        for (binding in HexpatFileResolver.importBindings(file)) {
            if (binding.target != null && binding.keySegments.size == 1 && binding.keySegments[0] == name) {
                return binding.target
            }
        }
        return null
    }

    private fun findInImportedFiles(identifier: HexpatIdentifier, name: String): HexpatNamedPsiNode? {
        val file = identifier.containingFile ?: return null
        val imported = HexpatFileResolver.importedFiles(file)
        if (imported.isEmpty()) return null
        val candidates = HexpatSymbols.findVisible(identifier.project, name, imported)
        if (candidates.isEmpty()) return null
        val order = HashMap<PsiFile, Int>(imported.size)
        imported.forEachIndexed { index, importedFile -> order.putIfAbsent(importedFile, index) }
        return candidates.minByOrNull { order[it.containingFile] ?: Int.MAX_VALUE }
    }

    private fun findSymbolInFile(file: PsiFile, name: String): HexpatNamedPsiNode? =
        HexpatSymbols.findVisible(file.project, name, listOf(file)).firstOrNull()

    private fun resolveSimple(identifier: HexpatIdentifier): HexpatNamedPsiNode? {
        val name = identifier.text
        val offset = identifier.textOffset
        var scope = SymtabUtils.getContextFor(identifier)
        while (scope != null) {
            val matches = ArrayList<HexpatNamedPsiNode>()
            collectOwnedDeclarations(scope, name, matches)
            pick(matches, offset)?.let { return it }
            scope = scope.context
        }
        return null
    }

    private fun globalFallback(identifier: HexpatIdentifier): HexpatNamedPsiNode? {
        val file = identifier.containingFile ?: return null
        val matches = ArrayList<HexpatNamedPsiNode>()
        collectAllDeclarations(file, identifier.text, matches)
        if (matches.isEmpty()) return null
        val topLevel = matches.filter { owningScope(it)?.hexpatNodeType() == "program" }
        return pick(topLevel.ifEmpty { matches }, identifier.textOffset)
    }

    private fun isMemberProperty(identifier: HexpatIdentifier): Boolean {
        val parent = identifier.parent ?: return false
        if (parent.hexpatNodeType() != "member_expression") return false
        val last = Trees.getChildren(parent).lastOrNull {
            it is HexpatIdentifier || it.hexpatNodeType() == "parent"
        }
        return last === identifier
    }

    private fun memberFieldFallback(identifier: HexpatIdentifier): HexpatNamedPsiNode? {
        val file = identifier.containingFile ?: return null
        val matches = ArrayList<HexpatNamedPsiNode>()
        collectAllDeclarations(file, identifier.text, matches)
        return matches.firstOrNull { declaration ->
            declaration.hexpatType in DECLARATION_NAME_PARENTS && isFieldDeclaration(declaration)
        }
    }

    private fun isFieldDeclaration(declaration: HexpatNamedPsiNode): Boolean {
        val scope = owningScope(declaration) ?: return false
        if (scope.hexpatNodeType() != "block") return false
        return scope.parent?.hexpatNodeType() in FIELD_CONTAINER_TYPES
    }

    private fun findMember(declaration: PsiElement, name: String): HexpatNamedPsiNode? {
        if (declaration.hexpatNodeType() == "using_declaration") {
            val typeNode = Trees.getChildren(declaration)
                .firstOrNull { it.hexpatNodeType() == "type" }
            val typeName = typeNode?.let { HexpatTypeInference.typeNameOfTypeNode(it) }
            val target = typeName?.let { resolveTypeName(declaration, it) }
            if (target != null && target !== declaration) {
                findMember(target, name)?.let { return it }
            }
        }
        for (child in Trees.getChildren(declaration)) {
            if (child is ScopeNode && child !is HexpatNamedPsiNode) {
                val matches = ArrayList<HexpatNamedPsiNode>()
                collectOwnedDeclarations(child, name, matches)
                pick(matches, Int.MAX_VALUE)?.let { return it }
            }
        }
        if (declaration is ScopeNode) {
            val matches = ArrayList<HexpatNamedPsiNode>()
            collectOwnedDeclarations(declaration, name, matches)
            pick(matches, Int.MAX_VALUE)?.let { return it }
        }
        return null
    }

    private fun pick(matches: List<HexpatNamedPsiNode>, offset: Int): HexpatNamedPsiNode? {
        if (matches.isEmpty()) return null
        var best: HexpatNamedPsiNode? = null
        for (match in matches) {
            if (match.textOffset <= offset && (best == null || match.textOffset >= best.textOffset)) {
                best = match
            }
        }
        return best ?: matches.first()
    }

    private fun collectOwnedDeclarations(
        element: PsiElement,
        name: String,
        result: MutableList<HexpatNamedPsiNode>,
    ) {
        for (child in Trees.getChildren(element)) {
            if (child is PsiWhiteSpace || child is PsiComment) continue
            if (child is ScopeNode) {
                if (child is HexpatNamedPsiNode && namesMatch(child, name)) {
                    result.add(child)
                }
                continue
            }
            if (child is HexpatNamedPsiNode && namesMatch(child, name)) {
                result.add(child)
            }
            collectOwnedDeclarations(child, name, result)
        }
    }

    private fun collectAllDeclarations(
        element: PsiElement,
        name: String,
        result: MutableList<HexpatNamedPsiNode>,
    ) {
        for (child in Trees.getChildren(element)) {
            if (child is PsiWhiteSpace || child is PsiComment) continue
            if (child is HexpatNamedPsiNode && namesMatch(child, name)) {
                result.add(child)
            }
            collectAllDeclarations(child, name, result)
        }
    }

    private fun namesMatch(declaration: HexpatNamedPsiNode, name: String): Boolean =
        HexpatSymbols.matchesName(declaration, name)
}
