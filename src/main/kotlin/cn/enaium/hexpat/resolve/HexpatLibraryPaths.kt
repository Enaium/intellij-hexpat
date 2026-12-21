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

import cn.enaium.hexpat.settings.HexpatSettings
import com.google.gson.JsonParser
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import java.io.File

/**
 * Discovers the `includes` directories shipped with an ImHex installation.
 *
 * ImHex bundles its internal Pattern Language libraries (`hex`, `std`, `type`)
 * next to the executable and under its per-user data directory. Both locations
 * and the additional data folders configured in ImHex's `settings.json` are
 * searched, mirroring `hex::paths::DataPath("includes")` from ImHex.
 */
object HexpatLibraryPaths {
    private val lock = Any()

    @Volatile
    private var cached: List<VirtualFile>? = null

    /**
     * Test hook. When non-null, [includeDirectories] returns these directories
     * instead of probing the local filesystem.
     */
    @Volatile
    internal var testIncludeDirectories: List<VirtualFile>? = null

    fun includeDirectories(): List<VirtualFile> {
        testIncludeDirectories?.let { override ->
            return override.filter { it.isDirectory }
        }
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            val discovered = discoverIncludeDirectories() + configuredIncludeDirectories()
            val unique = discovered.distinctBy { it.path }
            cached = unique
            return unique
        }
    }

    internal fun resetCache() {
        synchronized(lock) {
            cached = null
        }
    }

    private fun configuredIncludeDirectories(): List<VirtualFile> {
        val fileSystem = runCatching { LocalFileSystem.getInstance() }.getOrNull() ?: return emptyList()
        val roots = LinkedHashSet<String>()
        HexpatSettings.getInstanceOrNull()?.includePaths()?.let(roots::addAll)
        System.getenv("HEXPAT_INCLUDE_PATH")
            ?.split(File.pathSeparatorChar)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.let(roots::addAll)
        return roots.mapNotNull { path ->
            runCatching { fileSystem.findFileByPath(path) }.getOrNull()
        }.filter { it.isDirectory }
    }

    internal fun candidateIncludeDirectories(
        osName: String,
        env: Map<String, String>,
        userHome: String,
        executablePaths: List<String> = emptyList(),
        additionalFolders: List<String> = emptyList(),
    ): List<String> {
        val roots = LinkedHashSet<String>()
        val os = osName.lowercase()
        when {
            "mac" in os || "darwin" in os -> {
                roots.add("$userHome/Library/Application Support/imhex")
                roots.add("/Applications/ImHex.app/Contents/MacOS")
                roots.add("/Applications/ImHex.app/Contents/Resources")
                roots.add("$userHome/Applications/ImHex.app/Contents/MacOS")
                roots.add("$userHome/Applications/ImHex.app/Contents/Resources")
            }
            "win" in os -> {
                val localAppData = env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }
                    ?: "$userHome/AppData/Local"
                roots.add("$localAppData/imhex")
                roots.add("$localAppData/Programs/ImHex")
                env["ProgramFiles"]?.takeIf { it.isNotBlank() }?.let { roots.add("$it/ImHex") }
                env["ProgramFiles(x86)"]?.takeIf { it.isNotBlank() }?.let { roots.add("$it/ImHex") }
            }
            else -> {
                val dataHome = env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() } ?: "$userHome/.local/share"
                roots.add("$dataHome/imhex")
                val dataDirs = (env["XDG_DATA_DIRS"] ?: "/usr/local/share:/usr/share")
                    .split(':')
                    .filter { it.isNotBlank() }
                dataDirs.forEach { roots.add("$it/imhex") }
                roots.add("/opt/imhex")
                roots.add("/app/share/imhex")
                env["FLATPAK_ID"]?.takeIf { it.isNotBlank() }?.let {
                    roots.add("$userHome/.var/app/$it/data/imhex")
                }
            }
        }

        val executableRoots = LinkedHashSet<String>()
        for (executable in executablePaths) {
            val path = executable.replace('\\', '/').trimEnd('/')
            if (path.isEmpty()) continue
            val executableDir = path.substringBeforeLast('/', "")
            if (executableDir.isNotEmpty()) {
                executableRoots.add(executableDir)
                val prefix = executableDir.substringBeforeLast('/', "")
                if (prefix.isNotEmpty()) {
                    executableRoots.add("$prefix/share/imhex")
                }
            }
        }

        val includeDirectories = LinkedHashSet<String>()
        for (root in roots) {
            includeDirectories.add(normalize("$root/includes"))
        }
        for (root in executableRoots) {
            includeDirectories.add(normalize("$root/includes"))
        }
        for (folder in additionalFolders) {
            val normalized = normalize(folder)
            if (normalized.isEmpty()) continue
            includeDirectories.add("$normalized/includes")
            if (normalized.endsWith("/includes", ignoreCase = true)) {
                includeDirectories.add(normalized)
            }
        }
        return includeDirectories.toList()
    }

    private fun discoverIncludeDirectories(): List<VirtualFile> {
        val fileSystem = runCatching { LocalFileSystem.getInstance() }.getOrNull() ?: return emptyList()
        val osName = System.getProperty("os.name").orEmpty()
        val userHome = System.getProperty("user.home").orEmpty()
        val env = System.getenv()
        val additionalFolders = readAdditionalFolders(osName, userHome, env)
        val candidates = candidateIncludeDirectories(
            osName = osName,
            env = env,
            userHome = userHome,
            executablePaths = findExecutablesInPath(osName, env),
            additionalFolders = additionalFolders,
        )
        return candidates.mapNotNull { path ->
            runCatching { fileSystem.findFileByPath(path) }.getOrNull()
        }.filter { it.isDirectory }
    }

    private fun findExecutablesInPath(osName: String, env: Map<String, String>): List<String> {
        val names = if ("win" in osName.lowercase()) listOf("imhex.exe") else listOf("imhex")
        val pathEntries = env["PATH"].orEmpty().split(File.pathSeparatorChar).filter { it.isNotBlank() }
        val result = LinkedHashSet<String>()
        for (directory in pathEntries) {
            for (name in names) {
                val candidate = File(directory, name)
                if (!candidate.isFile) continue
                val resolved = runCatching { candidate.canonicalFile }.getOrDefault(candidate)
                result.add(resolved.path)
            }
        }
        return result.toList()
    }

    private fun readAdditionalFolders(osName: String, userHome: String, env: Map<String, String>): List<String> {
        val configFiles = LinkedHashSet<File>()
        val os = osName.lowercase()
        val configRoots = when {
            "mac" in os || "darwin" in os ->
                listOf("$userHome/Library/Application Support/imhex")
            "win" in os -> {
                val localAppData = env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }
                    ?: "$userHome/AppData/Local"
                listOf("$localAppData/imhex")
            }
            else -> {
                val configHome = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() }
                    ?: "$userHome/.config"
                listOf("$configHome/imhex")
            }
        }
        for (root in configRoots) {
            configFiles.add(File(root, "config/settings.json"))
        }
        return configFiles.flatMap { parseAdditionalFolders(it) }.distinct()
    }

    internal fun parseAdditionalFolders(file: File): List<String> {
        if (!file.isFile) return emptyList()
        return try {
            val root = JsonParser.parseString(file.readText()).asJsonObject
            val section = root.getAsJsonObject("hex.builtin.setting.folders") ?: return emptyList()
            val folders = section.getAsJsonArray("hex.builtin.setting.folders") ?: return emptyList()
            folders.mapNotNull { element ->
                if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                    element.asString
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun normalize(path: String): String {
        var normalized = path.replace('\\', '/')
        while (normalized.contains("//")) {
            normalized = normalized.replace("//", "/")
        }
        return normalized.trimEnd('/')
    }
}
