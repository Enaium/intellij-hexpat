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

package cn.enaium.hexpat.highlighting

import cn.enaium.hexpat.HexpatIcons
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import javax.swing.Icon

class HexpatColorSettingsPage : ColorSettingsPage {
    override fun getIcon(): Icon = HexpatIcons.FILE

    override fun getHighlighter(): SyntaxHighlighter = HexpatSyntaxHighlighter()

    override fun getDemoText(): String = """
        #include <std/core.pat>

        namespace auto demo {
            enum Kind : u8 {
                None,
                First = 1 ... 5,
            };

            struct Header<T> {
                u32 magic;
                T items[4] @ 0x10;
                u8 *ptr : u32;
            };

            fn read(ref u32 value) {
                u32 local = value + 1;
                return local;
            };
        }
    """.trimIndent()

    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey>? = null

    override fun getAttributeDescriptors(): Array<AttributesDescriptor> = ATTRIBUTES

    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY

    override fun getDisplayName(): String = "ImHex Patterns"

    companion object {
        private val ATTRIBUTES = arrayOf(
            AttributesDescriptor("Type definition", HexpatTextAttributes.TYPE_DEFINITION),
            AttributesDescriptor("Type parameter", HexpatTextAttributes.TYPE_PARAMETER),
            AttributesDescriptor("Namespace", HexpatTextAttributes.NAMESPACE),
            AttributesDescriptor("Built-in type", HexpatTextAttributes.BUILTIN_TYPE),
            AttributesDescriptor("Attribute", HexpatTextAttributes.ATTRIBUTE),
            AttributesDescriptor("Macro", HexpatTextAttributes.MACRO),
            AttributesDescriptor("Preprocessor directive", HexpatTextAttributes.PREPROCESSOR),
        )
    }
}
