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

import cn.enaium.hexpat.HexpatIcons
import cn.enaium.hexpat.HexpatLanguage
import cn.enaium.hexpat.editor.HexpatEditing
import cn.enaium.hexpat.highlighting.HexpatSyntaxHighlighter
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatFileResolver
import cn.enaium.hexpat.resolve.HexpatMacros
import cn.enaium.hexpat.resolve.HexpatResolver
import cn.enaium.hexpat.resolve.HexpatSymbols
import cn.enaium.treesitter.psi.Trees
import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.completion.InsertHandler
import com.intellij.codeInsight.completion.InsertionContext
import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.icons.AllIcons
import com.intellij.openapi.editor.Document
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.PsiElement
import com.intellij.util.ProcessingContext

class HexpatCompletionContributor : CompletionContributor() {
    override fun fillCompletionVariants(
        parameters: CompletionParameters,
        result: CompletionResultSet,
    ) {
        if (HexpatEditing.isInComment(parameters.originalFile.text, parameters.offset)) {
            result.stopHere()
            return
        }
        super.fillCompletionVariants(parameters, result)
    }

    init {
        extend(
            CompletionType.BASIC,
            PlatformPatterns.psiElement().withLanguage(HexpatLanguage),
            object : CompletionProvider<CompletionParameters>() {
                override fun addCompletions(
                    parameters: CompletionParameters,
                    context: ProcessingContext,
                    result: CompletionResultSet,
                ) {
                    val file = parameters.originalFile
                    val pathContext = HexpatPathCompletion.detect(file.text, parameters.offset)
                    if (pathContext != null) {
                        val pathResult = result.withPrefixMatcher(
                            PlainPrefixMatcher(pathContext.query, true),
                        )
                        for (suggestion in HexpatPathCompletion.suggestions(file, pathContext)) {
                            pathResult.addElement(createPathLookup(pathContext, suggestion))
                        }
                        pathResult.stopHere()
                        result.stopHere()
                        return
                    }

                    val qualifiedContext = HexpatQualifiedCompletion.detect(file, parameters.offset)
                    if (qualifiedContext != null) {
                        val owner = qualifiedContext.owner
                        if (owner != null) {
                            val qualifiedResult = result.withPrefixMatcher(
                                PlainPrefixMatcher(qualifiedContext.prefix, true),
                            )
                            val seen = HashSet<String>()
                            for (member in HexpatResolver.membersOf(owner)) {
                                addDeclarationLookup(member, seen, qualifiedResult)
                            }
                            qualifiedResult.stopHere()
                        }
                        result.stopHere()
                        return
                    }

                    for (keyword in KEYWORDS) {
                        result.addElement(createKeywordLookup(keyword))
                    }
                    val seen = HashSet<String>()
                    for (declaration in collectDeclarations(file)) {
                        addDeclarationLookup(declaration, seen, result)
                    }
                    for (macro in HexpatMacros.definitions(file).values.flatten()) {
                        val name = macro.macro?.name ?: continue
                        if (!seen.add(name)) continue
                        result.addElement(
                            LookupElementBuilder.create(macro, name)
                                .withIcon(AllIcons.Nodes.Constant)
                                .withTypeText("macro"),
                        )
                    }
                    for (imported in HexpatFileResolver.importedFiles(file)) {
                        for (declaration in collectDeclarations(imported)) {
                            if (!HexpatSymbols.isVisibleExport(declaration)) continue
                            addDeclarationLookup(declaration, seen, result)
                        }
                        for (macro in HexpatMacros.definitions(imported).values.flatten()) {
                            val name = macro.macro?.name ?: continue
                            if (!seen.add(name)) continue
                            result.addElement(
                                LookupElementBuilder.create(macro, name)
                                    .withIcon(AllIcons.Nodes.Constant)
                                    .withTypeText("macro"),
                            )
                        }
                    }
                }
            },
        )
    }

    private fun addDeclarationLookup(
        declaration: HexpatNamedPsiNode,
        seen: MutableSet<String>,
        result: CompletionResultSet,
    ) {
        val name = declaration.name ?: return
        if (!seen.add(name)) return
        result.addElement(createDeclarationLookup(declaration, name))
    }

    private fun collectDeclarations(root: PsiElement): List<HexpatNamedPsiNode> {
        val result = ArrayList<HexpatNamedPsiNode>()
        fun visit(element: PsiElement) {
            if (element is HexpatNamedPsiNode) result.add(element)
            for (child in Trees.getChildren(element)) {
                visit(child)
            }
        }
        visit(root)
        return result
    }

    companion object {
        private val KEYWORDS: Set<String> = HexpatSyntaxHighlighter.KEYWORDS +
            setOf("this", "parent", "null", "true", "false", "nan", "inf")

        internal fun createKeywordLookup(keyword: String): LookupElementBuilder {
            val isType = keyword in HexpatSyntaxHighlighter.BUILTIN_TYPES
            return LookupElementBuilder.create(keyword)
                .withIcon(if (isType) HexpatIcons.TYPE else HexpatIcons.KEYWORD)
                .withTypeText(if (isType) "type" else "keyword")
                .bold()
        }

        internal fun createDeclarationLookup(
            declaration: HexpatNamedPsiNode,
            name: String,
        ): LookupElementBuilder =
            LookupElementBuilder.create(declaration, name)
                .withIcon(HexpatIcons.forDeclaration(declaration))
                .withTypeText(declarationTypeText(declaration))

        internal fun createPathLookup(
            context: PathCompletionContext,
            suggestion: PathSuggestion,
        ): LookupElementBuilder {
            val icon = when {
                suggestion.directory -> AllIcons.Nodes.Folder
                HexpatFileResolver.isPatternFileName(suggestion.virtualFile.name) -> HexpatIcons.FILE
                else -> AllIcons.FileTypes.Any_type
            }
            val builder = LookupElementBuilder.create(suggestion.lookupString)
                .withIcon(icon)
                .withTypeText(suggestion.typeText)
                .withInsertHandler(pathInsertHandler(context, suggestion))
            return if (suggestion.directory) {
                builder.withTailText(context.kind.separator.toString(), true)
            } else {
                builder
            }
        }

        private fun pathInsertHandler(
            context: PathCompletionContext,
            suggestion: PathSuggestion,
        ): InsertHandler<LookupElement> = InsertHandler { insertion, _ ->
            val document = insertion.document
            var tail = insertion.tailOffset

            context.openingDelimiterToInsert?.let { delimiter ->
                val start = insertion.startOffset.coerceAtMost(tail)
                document.insertString(start, delimiter.toString())
                tail++
            }

            if (suggestion.directory) {
                tail = insertDirectorySeparator(document, tail, context.kind.separator)
                insertion.setTailOffset(tail)
                insertion.editor.caretModel.moveToOffset(tail)
                insertion.commitDocument()
                val editor = insertion.editor
                insertion.setLaterRunnable {
                    val controller = runCatching {
                        AutoPopupController.getInstance(insertion.project)
                    }.getOrNull()
                    if (controller != null) controller.scheduleAutoPopup(editor)
                }
                return@InsertHandler
            }

            tail = insertClosingDelimiter(document, tail, context.kind.closingDelimiter)
            insertion.setTailOffset(tail)
            insertion.editor.caretModel.moveToOffset(tail)
            insertion.commitDocument()
        }

        internal fun insertDirectorySeparator(document: Document, offset: Int, separator: Char): Int {
            val text = document.charsSequence
            if (offset >= text.length || text[offset] != separator) {
                document.insertString(offset, separator.toString())
            }
            return offset + 1
        }

        internal fun insertClosingDelimiter(document: Document, offset: Int, closing: Char?): Int {
            if (closing == null) return offset
            val text = document.charsSequence
            if (offset < text.length && text[offset] == closing) return offset + 1
            var index = offset
            while (index < text.length && text[index] != '\n') {
                if (text[index] == closing) return offset
                index++
            }
            document.insertString(offset, closing.toString())
            return offset + 1
        }

        private fun declarationTypeText(declaration: HexpatNamedPsiNode): String? =
            when (declaration.hexpatNodeType()) {
                "function_declaration" -> "function"
                "struct_declaration" -> "struct"
                "union_declaration" -> "union"
                "enum_declaration" -> "enum"
                "enum_entry" -> "constant"
                "bitfield_declaration" -> "bitfield"
                "bitfield_field" -> "field"
                "using_declaration" -> "type alias"
                "namespace_declaration" -> "namespace"
                "parameter" -> "parameter"
                "template_parameter" -> "type"
                "variable_declarator", "pointer_declarator" -> "variable"
                else -> declaration.hexpatNodeType()?.substringBefore('_')
            }
    }
}
