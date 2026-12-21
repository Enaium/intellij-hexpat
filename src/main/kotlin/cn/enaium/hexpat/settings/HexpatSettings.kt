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

package cn.enaium.hexpat.settings

import cn.enaium.hexpat.resolve.HexpatLibraryPaths
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.options.Configurable
import java.awt.BorderLayout
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea

@State(name = "HexpatSettings", storages = [Storage("hexpat.xml")])
class HexpatSettings : PersistentStateComponent<HexpatSettings.SettingsState> {
    data class SettingsState(
        var includePaths: MutableList<String> = mutableListOf(),
    )

    private var myState: SettingsState = SettingsState()

    override fun getState(): SettingsState = myState

    override fun loadState(state: SettingsState) {
        myState = state
    }

    fun includePaths(): List<String> = myState.includePaths.toList()

    fun setIncludePaths(paths: List<String>) {
        myState.includePaths = paths.toMutableList()
    }

    companion object {
        fun getInstanceOrNull(): HexpatSettings? = runCatching {
            ApplicationManager.getApplication().service<HexpatSettings>()
        }.getOrNull()
    }
}

class HexpatSettingsConfigurable : Configurable {
    private var panel: JPanel? = null
    private var textArea: JTextArea? = null

    override fun getDisplayName(): String = "ImHex Pattern Language"

    override fun createComponent(): JComponent {
        val area = JTextArea(8, 48)
        area.lineWrap = false
        area.wrapStyleWord = false
        val label = JLabel("Additional include/library roots (one per line):")
        val content = JPanel(BorderLayout(0, 6))
        content.add(label, BorderLayout.NORTH)
        content.add(JScrollPane(area), BorderLayout.CENTER)
        content.border = BorderFactory.createEmptyBorder(8, 8, 8, 8)
        textArea = area
        panel = content
        reset()
        return content
    }

    override fun isModified(): Boolean {
        val current = parsePaths(textArea?.text.orEmpty())
        val configured: List<String> = HexpatSettings.getInstanceOrNull()?.includePaths() ?: emptyList()
        return current != configured
    }

    override fun apply() {
        val settings = HexpatSettings.getInstanceOrNull() ?: return
        settings.setIncludePaths(parsePaths(textArea?.text.orEmpty()))
        HexpatLibraryPaths.resetCache()
    }

    override fun reset() {
        textArea?.text = HexpatSettings.getInstanceOrNull()?.includePaths()?.joinToString("\n").orEmpty()
    }

    override fun disposeUIResources() {
        panel = null
        textArea = null
    }

    private fun parsePaths(text: String): List<String> =
        text.replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}
