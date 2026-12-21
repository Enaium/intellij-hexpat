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

import cn.enaium.hexpat.HexpatLanguage
import com.intellij.psi.codeStyle.CodeStyleSettingsCustomizable
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider

/**
 * Provides default indentation and a sample for the hexpat code style page.
 */
@Suppress("OVERRIDE_DEPRECATION")
class HexpatCodeStyleProvider : LanguageCodeStyleSettingsProvider() {
    override fun getLanguage(): com.intellij.lang.Language = HexpatLanguage

    override fun getCodeSample(settingsType: SettingsType): String = """
        #include <std/mem.pat>
        import std.mem;

        struct Header {
            u32 magic;
            u16 version;

            fn description() {
                return "ImHex";
            };
        };

        enum Kind : u8 {
            First = 1,
            Second = 2,
        };
    """.trimIndent()

    override fun getDefaultCommonSettings(): CommonCodeStyleSettings {
        val settings = CommonCodeStyleSettings(HexpatLanguage)
        settings.indentOptions?.apply {
            INDENT_SIZE = 4
            CONTINUATION_INDENT_SIZE = 4
            TAB_SIZE = 4
            USE_TAB_CHARACTER = false
        }
        settings.KEEP_LINE_BREAKS = true
        settings.KEEP_BLANK_LINES_IN_CODE = 2
        return settings
    }

    override fun customizeSettings(
        settings: CodeStyleSettingsCustomizable,
        settingsType: SettingsType,
    ) {
    }
}
