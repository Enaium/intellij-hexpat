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

package cn.enaium.hexpat.formatting

import cn.enaium.hexpat.psi.hexpatNodeType
import com.intellij.formatting.Alignment
import com.intellij.formatting.Block
import com.intellij.formatting.ChildAttributes
import com.intellij.formatting.FormattingContext
import com.intellij.formatting.FormattingModel
import com.intellij.formatting.FormattingModelBuilder
import com.intellij.formatting.FormattingModelProvider
import com.intellij.formatting.Indent
import com.intellij.formatting.Spacing
import com.intellij.formatting.Wrap
import com.intellij.lang.ASTNode
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.TokenType

/**
 * Builds a spacing/indentation formatting model for tree-sitter hexpat PSI.
 * Existing line breaks are preserved; indentation, punctuation and operator
 * spacing are normalized.
 */
class HexpatFormattingModelBuilder : FormattingModelBuilder {
    override fun createModel(context: FormattingContext): FormattingModel {
        val root = HexpatFormattingBlock(
            node = context.node,
            parent = null,
            indent = Indent.getNoneIndent(),
        )
        return FormattingModelProvider.createFormattingModelForPsiFile(
            context.containingFile,
            root,
            context.codeStyleSettings,
        )
    }
}

internal class HexpatFormattingBlock(
    private val node: ASTNode,
    private val parent: HexpatFormattingBlock?,
    private val indent: Indent?,
) : Block {
    private val childBlocks: List<Block> by lazy {
        node.getChildren(null)
            .asSequence()
            .filterNot { it.isIgnoredWhiteSpace() }
            .map { child ->
                HexpatFormattingBlock(
                    node = child,
                    parent = this,
                    indent = indentForChild(child),
                )
            }
            .toList()
    }

    private val type: String? get() = node.hexpatNodeType()

    override fun getTextRange() = node.textRange

    override fun getSubBlocks(): List<Block> = childBlocks

    override fun getWrap(): Wrap? = null

    override fun getIndent(): Indent? = indent

    override fun getAlignment(): Alignment? = null

    override fun getSpacing(child1: Block?, child2: Block): Spacing? {
        if (child1 !is HexpatFormattingBlock) return null
        return HexpatFormattingRules.spacing(
            parentType = type,
            left = child1.lastTokenText(),
            right = (child2 as? HexpatFormattingBlock)?.firstTokenText() ?: return null,
        )
    }

    override fun getChildAttributes(newChildIndex: Int): ChildAttributes {
        val parentType = type
        if (parentType in BLOCK_CONTAINERS) {
            return ChildAttributes(Indent.getNormalIndent(), null)
        }
        if (parentType in CONTINUATION_CONTAINERS) {
            return ChildAttributes(Indent.getContinuationIndent(), null)
        }
        if (newChildIndex > 0 && newChildIndex <= childBlocks.size) {
            return ChildAttributes.DELEGATE_TO_PREV_CHILD
        }
        return ChildAttributes(Indent.getNoneIndent(), null)
    }

    override fun isIncomplete(): Boolean = false

    override fun isLeaf(): Boolean = childBlocks.isEmpty()

    private fun indentForChild(child: ASTNode): Indent {
        val childType = child.hexpatNodeType()
        val childText = child.text.trim()
        if (type in BLOCK_CONTAINERS) {
            if (childType == "block" || childType == "match_body" || childType == "enum_body") {
                return Indent.getNoneIndent()
            }
            if (childText == "{" || childText == "}" || childText == "]" || childText == ">") {
                return Indent.getNoneIndent()
            }
            return Indent.getNormalIndent()
        }
        if (type in CONTINUATION_CONTAINERS) {
            return Indent.getContinuationIndent()
        }
        return Indent.getNoneIndent()
    }

    internal fun firstTokenText(): String = node.firstToken()
    internal fun lastTokenText(): String = node.lastToken()

    private fun ASTNode.firstToken(): String {
        var current = this
        while (true) {
            val child = current.getChildren(null)
                .firstOrNull { !it.isIgnoredWhiteSpace() }
                ?: return current.text.trim()
            current = child
        }
    }

    private fun ASTNode.lastToken(): String {
        var current = this
        while (true) {
            val child = current.getChildren(null)
                .lastOrNull { !it.isIgnoredWhiteSpace() }
                ?: return current.text.trim()
            current = child
        }
    }

    private fun ASTNode.isIgnoredWhiteSpace(): Boolean =
        elementType === TokenType.WHITE_SPACE || psi is PsiWhiteSpace

    companion object {
        internal val BLOCK_CONTAINERS = setOf("block", "match_body", "enum_body")
        internal val CONTINUATION_CONTAINERS = setOf(
            "parameter_list",
            "argument_list",
            "template_parameter_list",
            "template_argument_list",
        )
    }
}

internal data class HexpatSpacingRule(
    val spaces: Int,
    val minLineFeeds: Int = 0,
)

/**
 * Pure spacing rules, separated from the platform model so they can be tested
 * without a live editor.
 */
internal object HexpatFormattingRules {
    private val NO_SPACE_BEFORE = setOf(
        ";", ",", ")", "]", "}", ".", "::", ":",
    )
    private val NO_SPACE_AFTER = setOf(
        "(", "[", ".", "::",
    )
    private val CONTROL_PAREN_KEYWORDS = setOf(
        "if", "while", "for", "match", "try", "catch", "sizeof", "addressof",
    )
    private val BINARY_OPERATORS = setOf(
        "=", "+", "-", "*", "/", "%", "&", "|", "^", "~", "!",
        "==", "!=", "<=", ">=", "&&", "||", "^^",
        "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=",
        "?", "@",
    )

    fun rule(parentType: String?, left: String, right: String): HexpatSpacingRule? {
        if (left.isEmpty() || right.isEmpty()) return null
        val parentIsBlock = parentType in HexpatFormattingBlock.BLOCK_CONTAINERS
        if (parentIsBlock && left == "{" && right == "}") return HexpatSpacingRule(0, 0)
        if (parentIsBlock && left == "{") return HexpatSpacingRule(0, 1)
        if (parentIsBlock && right == "}") return HexpatSpacingRule(0, 1)

        if (parentType?.contains("unary_expression") == true) {
            return HexpatSpacingRule(0)
        }
        if (left == "<" || left == ">" || right == "<" || right == ">") {
            val comparison = parentType?.contains("binary_expression") == true
            return HexpatSpacingRule(if (comparison) 1 else 0)
        }
        if (right in NO_SPACE_BEFORE) return HexpatSpacingRule(0)
        if (left in NO_SPACE_AFTER) return HexpatSpacingRule(0)
        if (left == "," || left == ":") return HexpatSpacingRule(1)
        if (left == "{" || right == "{") return HexpatSpacingRule(1)
        if (right == "(") {
            return HexpatSpacingRule(if (left in CONTROL_PAREN_KEYWORDS) 1 else 0)
        }
        if (left in BINARY_OPERATORS || right in BINARY_OPERATORS) {
            return HexpatSpacingRule(1)
        }
        if (left == ";" || left == "}") return HexpatSpacingRule(1)
        if (isWordChar(left.lastOrNull()) && isWordChar(right.firstOrNull())) {
            return HexpatSpacingRule(1)
        }
        if (left == ")" && isWordChar(right.firstOrNull())) return HexpatSpacingRule(1)
        return HexpatSpacingRule(0)
    }

    fun spacing(parentType: String?, left: String, right: String): Spacing? {
        val rule = rule(parentType, left, right) ?: return null
        return Spacing.createSpacing(rule.spaces, rule.spaces, rule.minLineFeeds, true, 1)
    }

    private fun isWordChar(ch: Char?): Boolean =
        ch != null && (ch.isLetterOrDigit() || ch == '_' || ch == '"' || ch == '\'')
}
