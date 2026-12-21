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

package cn.enaium.hexpat.stub

/**
 * Stub element types for hexpat declarations.
 *
 * Public static fields are discovered by the `com.intellij.stubElementTypeHolder`
 * extension point; do not rename the fields without bumping the stub version.
 */
object HexpatStubTypes {
    @JvmField
    val FUNCTION_DECLARATION: HexpatDeclarationStubType = HexpatDeclarationStubType("function_declaration")

    @JvmField
    val STRUCT_DECLARATION: HexpatDeclarationStubType = HexpatDeclarationStubType("struct_declaration")

    @JvmField
    val UNION_DECLARATION: HexpatDeclarationStubType = HexpatDeclarationStubType("union_declaration")

    @JvmField
    val ENUM_DECLARATION: HexpatDeclarationStubType = HexpatDeclarationStubType("enum_declaration")

    @JvmField
    val BITFIELD_DECLARATION: HexpatDeclarationStubType = HexpatDeclarationStubType("bitfield_declaration")

    @JvmField
    val USING_DECLARATION: HexpatDeclarationStubType = HexpatDeclarationStubType("using_declaration")

    @JvmField
    val NAMESPACE_DECLARATION: HexpatDeclarationStubType = HexpatDeclarationStubType("namespace_declaration")

    @JvmField
    val VARIABLE_DECLARATOR: HexpatDeclarationStubType = HexpatDeclarationStubType("variable_declarator")

    @JvmField
    val POINTER_DECLARATOR: HexpatDeclarationStubType = HexpatDeclarationStubType("pointer_declarator")

    @JvmField
    val ENUM_ENTRY: HexpatDeclarationStubType = HexpatDeclarationStubType("enum_entry")

    @JvmField
    val PARAMETER: HexpatDeclarationStubType = HexpatDeclarationStubType("parameter")

    @JvmField
    val BITFIELD_FIELD: HexpatDeclarationStubType = HexpatDeclarationStubType("bitfield_field")

    @JvmField
    val TEMPLATE_PARAMETER: HexpatDeclarationStubType = HexpatDeclarationStubType("template_parameter")

    val all: List<HexpatDeclarationStubType> = listOf(
        FUNCTION_DECLARATION,
        STRUCT_DECLARATION,
        UNION_DECLARATION,
        ENUM_DECLARATION,
        BITFIELD_DECLARATION,
        USING_DECLARATION,
        NAMESPACE_DECLARATION,
        VARIABLE_DECLARATOR,
        POINTER_DECLARATOR,
        ENUM_ENTRY,
        PARAMETER,
        BITFIELD_FIELD,
        TEMPLATE_PARAMETER,
    )
}
