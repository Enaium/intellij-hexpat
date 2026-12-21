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

package cn.enaium.hexpat

import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.hexpatNodeType
import cn.enaium.hexpat.resolve.HexpatResolver
import com.intellij.icons.AllIcons
import com.intellij.openapi.util.IconLoader
import javax.swing.Icon

/**
 * Icon resources for the plugin and PSI presentation.
 *
 * The ImHex logo is used for the plugin and `.hexpat`/`.pat`/`.hexinc` files.
 * Completion and PSI elements use IntelliJ Platform's built-in node icons.
 */
object HexpatIcons {
    val FILE: Icon by lazy { IconLoader.getIcon("/icons/imhex.svg", HexpatIcons::class.java) }

    val KEYWORD: Icon = AllIcons.Nodes.Word

    val TYPE: Icon = AllIcons.Nodes.Type

    fun forDeclaration(declaration: HexpatNamedPsiNode): Icon {
        return when (declaration.hexpatNodeType()) {
            "function_declaration" -> AllIcons.Nodes.Function
            "struct_declaration",
            "union_declaration",
            "bitfield_declaration",
            -> AllIcons.Nodes.Class

            "enum_declaration" -> AllIcons.Nodes.Enum
            "enum_entry" -> AllIcons.Nodes.Constant
            "using_declaration" -> AllIcons.Nodes.Alias
            "namespace_declaration" -> AllIcons.Nodes.Package
            "parameter" -> AllIcons.Nodes.Parameter
            "template_parameter" -> AllIcons.Nodes.Type
            "bitfield_field" -> AllIcons.Nodes.Field
            "variable_declarator",
            "pointer_declarator",
            -> variableIcon(declaration)

            else -> AllIcons.Nodes.Variable
        }
    }

    private fun variableIcon(declaration: HexpatNamedPsiNode): Icon {
        val scope = HexpatResolver.owningScope(declaration) ?: return AllIcons.Nodes.Gvariable
        return when (scope.hexpatNodeType()) {
            "program" -> AllIcons.Nodes.Gvariable
            "block" -> when (scope.parent?.hexpatNodeType()) {
                "struct_declaration",
                "union_declaration",
                "bitfield_declaration",
                -> AllIcons.Nodes.Field

                "namespace_declaration" -> AllIcons.Nodes.Gvariable
                "function_declaration" -> AllIcons.Nodes.Variable
                else -> AllIcons.Nodes.Variable
            }

            else -> AllIcons.Nodes.Variable
        }
    }
}
