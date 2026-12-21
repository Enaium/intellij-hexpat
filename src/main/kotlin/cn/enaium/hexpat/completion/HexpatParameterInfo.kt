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

import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatResolver
import cn.enaium.treesitter.psi.Trees
import com.intellij.lang.parameterInfo.CreateParameterInfoContext
import com.intellij.lang.parameterInfo.ParameterInfoHandler
import com.intellij.lang.parameterInfo.ParameterInfoUIContext
import com.intellij.lang.parameterInfo.UpdateParameterInfoContext
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace

data class HexpatSignature(
    val functionName: String,
    val parameters: List<String>,
) {
    fun display(): String = "$functionName(${parameters.joinToString(", ")})"
}

object HexpatParameterInfo {
    fun findCall(file: PsiFile, offset: Int): PsiElement? {
        val start = (offset - 1).coerceIn(0, file.textLength.coerceAtLeast(0))
        var current = file.findElementAt(start)
        var depth = 0
        while (current != null && depth < 20) {
            if (current.hexpatNodeType() == "argument_list") {
                val parent = current.parent
                if (parent?.hexpatNodeType() == "call_expression") return parent
            }
            if (current.hexpatNodeType() == "call_expression") return current
            if (current is PsiFile) break
            current = current.parent
            depth++
        }
        return null
    }

    fun signatureFor(call: PsiElement): HexpatSignature? {
        if (call.hexpatNodeType() != "call_expression") return null
        val children = Trees.getChildren(call)
        val argumentList = children.firstOrNull { it.hexpatNodeType() == "argument_list" }
        val callee = children.firstOrNull { it !== argumentList && it !is PsiWhiteSpace && it.text != "(" }
            ?: return null
        val identifier = callee as? HexpatIdentifier
            ?: Trees.getDescendants(callee).filterIsInstance<HexpatIdentifier>().lastOrNull()
            ?: return null
        val declaration = HexpatResolver.resolve(identifier) as? HexpatNamedPsiNode ?: return null
        if (declaration.hexpatNodeType() != "function_declaration") return null
        val parameterList = Trees.getChildren(declaration)
            .firstOrNull { it.hexpatNodeType() == "parameter_list" }
        val parameters = parameterList?.let { list ->
            Trees.getChildren(list)
                .filter { it.hexpatNodeType() == "parameter" }
                .map { collapse(it.text) }
        }.orEmpty()
        return HexpatSignature(declaration.name ?: identifier.text, parameters)
    }

    fun parameterIndex(argumentListText: String, caretRelativeOffset: Int): Int {
        var index = 0
        var depth = 0
        var inString = false
        var inChar = false
        var escaped = false
        var started = false
        val end = caretRelativeOffset.coerceIn(0, argumentListText.length)
        for (i in 0 until end) {
            val c = argumentListText[i]
            if (!started) {
                if (c == '(') started = true
                continue
            }
            if (escaped) {
                escaped = false
                continue
            }
            when {
                inString -> {
                    if (c == '\\') escaped = true
                    else if (c == '"') inString = false
                }
                inChar -> {
                    if (c == '\\') escaped = true
                    else if (c == '\'') inChar = false
                }
                c == '"' -> inString = true
                c == '\'' -> inChar = true
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> if (depth > 0) depth--
                c == ',' && depth == 0 -> index++
            }
        }
        return index
    }

    private fun collapse(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()
}

class HexpatParameterInfoHandler : ParameterInfoHandler<PsiElement, HexpatSignature> {
    override fun findElementForParameterInfo(context: CreateParameterInfoContext): PsiElement? {
        val call = HexpatParameterInfo.findCall(context.file, context.offset) ?: return null
        val signature = HexpatParameterInfo.signatureFor(call) ?: return null
        context.itemsToShow = arrayOf(signature)
        context.highlightedElement = call
        return call
    }

    override fun showParameterInfo(element: PsiElement, context: CreateParameterInfoContext) {
        if (context.itemsToShow.isNullOrEmpty()) return
        context.showHint(element, element.textOffset, this)
    }

    override fun findElementForUpdatingParameterInfo(context: UpdateParameterInfoContext): PsiElement? =
        HexpatParameterInfo.findCall(context.file, context.offset)
            ?.takeIf { HexpatParameterInfo.signatureFor(it) != null }

    override fun updateParameterInfo(parameterOwner: PsiElement, context: UpdateParameterInfoContext) {
        val argumentList = parameterOwner.children.firstOrNull { it.hexpatNodeType() == "argument_list" }
            ?: return
        val relative = context.offset - argumentList.textRange.startOffset
        context.setCurrentParameter(HexpatParameterInfo.parameterIndex(argumentList.text, relative))
    }

    override fun updateUI(signature: HexpatSignature, context: ParameterInfoUIContext) {
        val display = signature.display()
        val index = context.currentParameterIndex
        if (index !in signature.parameters.indices) {
            context.setupUIComponentPresentation(display, -1, -1, false, false, false, context.defaultParameterColor)
            return
        }
        var start = signature.functionName.length + 1
        for (i in 0 until index) {
            start += signature.parameters[i].length + 2
        }
        val end = start + signature.parameters[index].length
        context.setupUIComponentPresentation(display, start, end, false, false, false, context.defaultParameterColor)
    }
}
