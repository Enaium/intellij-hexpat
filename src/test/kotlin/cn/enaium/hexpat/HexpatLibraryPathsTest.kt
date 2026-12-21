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

import cn.enaium.hexpat.resolve.HexpatLibraryPaths
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class HexpatLibraryPathsTest {
    @Test
    fun `discovers macOS installation user data and configured folders`() {
        val paths = HexpatLibraryPaths.candidateIncludeDirectories(
            osName = "Mac OS X",
            env = mapOf("PATH" to ""),
            userHome = "/Users/tester",
            executablePaths = listOf("/Applications/ImHex.app/Contents/MacOS/imhex"),
            additionalFolders = listOf(
                "/opt/custom-libs",
                "/opt/direct/includes",
            ),
        )

        assertTrue("/Applications/ImHex.app/Contents/MacOS/includes" in paths)
        assertTrue("/Users/tester/Library/Application Support/imhex/includes" in paths)
        assertTrue("/opt/custom-libs/includes" in paths)
        assertTrue("/opt/direct/includes" in paths)
        assertTrue("/opt/direct/includes/includes" in paths)
    }

    @Test
    fun `discovers Linux xdg directories and executable prefix`() {
        val paths = HexpatLibraryPaths.candidateIncludeDirectories(
            osName = "Linux",
            env = mapOf(
                "XDG_DATA_HOME" to "/home/tester/.local/share",
                "XDG_DATA_DIRS" to "/usr/local/share:/usr/share",
            ),
            userHome = "/home/tester",
            executablePaths = listOf("/opt/imhex/bin/imhex"),
        )

        assertTrue("/home/tester/.local/share/imhex/includes" in paths)
        assertTrue("/usr/share/imhex/includes" in paths)
        assertTrue("/opt/imhex/share/imhex/includes" in paths)
        assertTrue("/opt/imhex/bin/includes" in paths)
    }

    @Test
    fun `discovers Windows local app data and program files`() {
        val paths = HexpatLibraryPaths.candidateIncludeDirectories(
            osName = "Windows 11",
            env = mapOf(
                "LOCALAPPDATA" to "C:\\Users\\tester\\AppData\\Local",
                "ProgramFiles" to "C:\\Program Files",
                "ProgramFiles(x86)" to "C:\\Program Files (x86)",
                "PATH" to "",
            ),
            userHome = "C:\\Users\\tester",
            executablePaths = listOf("C:\\Program Files\\ImHex\\imhex.exe"),
        )

        assertTrue("C:/Users/tester/AppData/Local/imhex/includes" in paths)
        assertTrue("C:/Program Files/ImHex/includes" in paths)
        assertTrue("C:/Program Files (x86)/ImHex/includes" in paths)
        assertTrue("C:/Users/tester/AppData/Local/Programs/ImHex/includes" in paths)
    }

    @Test
    fun `parses additional folders from ImHex settings`(@TempDir tempDir: Path) {
        val settings = tempDir.resolve("settings.json")
        Files.writeString(
            settings,
            """
                {
                    "hex.builtin.setting.folders": {
                        "hex.builtin.setting.folders": [
                            "/data/my-libs",
                            "C:\\patterns"
                        ],
                        "hex.builtin.setting.folders.description": []
                    }
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("/data/my-libs", "C:\\patterns"),
            HexpatLibraryPaths.parseAdditionalFolders(settings.toFile()),
        )
    }
}
