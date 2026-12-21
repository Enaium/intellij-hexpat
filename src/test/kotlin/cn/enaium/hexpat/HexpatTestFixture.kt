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

import cn.enaium.hexpat.ast.HexpatASTFactory
import cn.enaium.hexpat.parser.HexpatParserDefinition
import cn.enaium.hexpat.psi.HexpatIdentifier
import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.hexpat.psi.HexpatPsiFile
import cn.enaium.hexpat.resolve.HexpatLibraryPaths
import cn.enaium.treesitter.psi.Trees
import com.intellij.ide.plugins.PluginUtil
import com.intellij.lang.ASTNode
import com.intellij.lang.DefaultASTFactory
import com.intellij.lang.DefaultASTFactoryImpl
import com.intellij.lang.LanguageASTFactory
import com.intellij.lang.LanguageParserDefinitions
import com.intellij.lang.PsiBuilderFactory
import com.intellij.lang.impl.PsiBuilderFactoryImpl
import com.intellij.mock.MockApplication
import com.intellij.mock.MockDocument
import com.intellij.mock.MockFileDocumentManagerImpl
import com.intellij.mock.MockProject
import com.intellij.mock.MockPsiManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.editor.Document
import com.intellij.openapi.extensions.ExtensionPoint
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.FileTypeRegistry
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.impl.ProgressManagerImpl
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.pom.PomModel
import com.intellij.psi.FileViewProvider
import com.intellij.pom.PomModelAspect
import com.intellij.pom.PomTransaction
import com.intellij.pom.event.PomModelListener
import com.intellij.pom.tree.TreeAspect
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.SingleRootFileViewProvider
import com.intellij.psi.impl.DebugUtil
import com.intellij.psi.impl.source.codeStyle.IndentHelper
import com.intellij.psi.impl.source.tree.TreeCopyHandler
import com.intellij.testFramework.LightVirtualFile
import com.intellij.util.Function
import java.util.concurrent.atomic.AtomicInteger

object HexpatTestFixture {
    val disposable: Disposable = Disposer.newDisposable("intellij-hexpat-tests")
    val application: MockApplication = MockApplication.setUp(disposable)
    val parserDefinition: HexpatParserDefinition
    val project: MockProject
    val psiManager: TestPsiManager
    private val fileCounter = AtomicInteger()

    init {
        application.registerService(PsiBuilderFactory::class.java, PsiBuilderFactoryImpl())
        application.registerService(PluginUtil::class.java, object : PluginUtil {
            override fun getCallerPlugin(stackDepth: Int): PluginId = PluginId.getId("cn.enaium.hexpat")
            override fun findPluginId(throwable: Throwable): PluginId = PluginId.getId("cn.enaium.hexpat")
        })
        application.registerService(DefaultASTFactory::class.java, DefaultASTFactoryImpl())
        application.registerService(ProgressManager::class.java, ProgressManagerImpl())
        application.registerService(IndentHelper::class.java, object : IndentHelper() {
            override fun getIndent(file: PsiFile, node: ASTNode): Int = 0

            override fun getIndent(file: PsiFile, node: ASTNode, allowDocComment: Boolean): Int = 0
        })
        application.registerService(
            FileDocumentManager::class.java,
            MockFileDocumentManagerImpl(null, object : Function<CharSequence, Document> {
                override fun `fun`(t: CharSequence): Document = MockDocument()
            }),
        )

        parserDefinition = HexpatParserDefinition()
        LanguageParserDefinitions.INSTANCE.addExplicitExtension(HexpatLanguage, parserDefinition)
        LanguageASTFactory.INSTANCE.addExplicitExtension(HexpatLanguage, HexpatASTFactory())

        val extensionArea = application.extensionArea
        if (!extensionArea.hasExtensionPoint("com.intellij.treeCopyHandler")) {
            extensionArea.registerExtensionPoint(
                "com.intellij.treeCopyHandler",
                TreeCopyHandler::class.java.name,
                ExtensionPoint.Kind.INTERFACE,
                false,
            )
        }
        FileTypeRegistry.setInstanceSupplier { TestFileTypeRegistry }

        project = MockProject(application.picoContainer, disposable)
        psiManager = TestPsiManager(project)
        project.registerService(PsiManager::class.java, psiManager)
        project.registerService(TreeAspect::class.java, TreeAspect())
        project.registerService(PomModel::class.java, TestPomModel)

        // Deterministic tests: internal-library discovery is opted into per test.
        HexpatLibraryPaths.testIncludeDirectories = emptyList()
    }

    private object TestPomModel : UserDataHolderBase(), PomModel {
        @Suppress("UNCHECKED_CAST")
        override fun <T : PomModelAspect?> getModelAspect(aspect: Class<T>): T? =
            if (aspect == TreeAspect::class.java) TreeAspect() as T else null

        override fun addModelListener(listener: PomModelListener) {}

        override fun addModelListener(listener: PomModelListener, parentDisposable: Disposable) {}

        override fun removeModelListener(listener: PomModelListener) {}

        @Suppress("DEPRECATION")
        override fun runTransaction(transaction: PomTransaction) {
            DebugUtil.startPsiModification("test transaction")
            try {
                transaction.run()
            } finally {
                DebugUtil.finishPsiModification()
            }
        }
    }

    private object TestFileTypeRegistry : FileTypeRegistry() {
        override fun isFileIgnored(file: VirtualFile): Boolean = false

        override fun getRegisteredFileTypes(): Array<FileType> = arrayOf(HexpatFileType)

        override fun getFileTypeByFile(file: VirtualFile): FileType = HexpatFileType

        override fun getFileTypeByFileName(fileName: String): FileType = HexpatFileType

        override fun getFileTypeByExtension(extension: String): FileType = HexpatFileType

        override fun findFileTypeByName(name: String): FileType? =
            HexpatFileType.takeIf { it.name == name }
    }

    fun createFile(source: String): HexpatPsiFile {
        val name = "test${fileCounter.incrementAndGet()}.hexpat"
        val virtualFile = LightVirtualFile(name, HexpatFileType, source)
        return psiManager.open(virtualFile)
    }

    fun createFileTree(spec: Map<String, String>): Map<String, HexpatPsiFile> {
        val root = TestVirtualFile("root", directory = true)
        val directories = HashMap<String, TestVirtualFile>()
        directories[""] = root

        fun directory(path: String): TestVirtualFile {
            if (path.isEmpty()) return root
            directories[path]?.let { return it }
            val directory = TestVirtualFile(path.substringAfterLast('/'), directory = true)
            directory(path.substringBeforeLast('/', "")).addChild(directory)
            directories[path] = directory
            return directory
        }

        val result = LinkedHashMap<String, HexpatPsiFile>()
        for ((path, source) in spec) {
            val normalized = path.trim('/')
            val virtualFile = TestVirtualFile(normalized.substringAfterLast('/'), directory = false, text = source)
            directory(normalized.substringBeforeLast('/', "")).addChild(virtualFile)
            result[path] = psiManager.open(virtualFile)
        }
        return result
    }
}

class TestVirtualFile(
    private val simpleName: String,
    private val directory: Boolean,
    text: CharSequence = "",
) : LightVirtualFile(simpleName, HexpatFileType, text) {
    private var directoryParent: TestVirtualFile? = null
    private val childFiles = ArrayList<VirtualFile>()

    fun addChild(child: TestVirtualFile) {
        child.directoryParent = this
        childFiles.add(child)
    }

    override fun getParent(): VirtualFile? = directoryParent

    override fun getChildren(): Array<VirtualFile> = childFiles.toTypedArray()

    override fun findChild(name: String): VirtualFile? = childFiles.firstOrNull { it.name == name }

    override fun contentsToByteArray(): ByteArray =
        getContent().toString().toByteArray(Charsets.UTF_8)

    override fun isDirectory(): Boolean = directory

    override fun getPath(): String = "${directoryParent?.path ?: "TEST_ROOT"}/$simpleName"

    override fun getName(): String = simpleName
}

class TestPsiManager(project: MockProject) : MockPsiManager(project) {
    private val files = HashMap<VirtualFile, PsiFile>()

    fun open(virtualFile: VirtualFile): HexpatPsiFile {
        files[virtualFile]?.let { return it as HexpatPsiFile }
        val provider = SingleRootFileViewProvider(this, virtualFile, false, HexpatFileType)
        val psi = provider.getPsi(HexpatLanguage) as? HexpatPsiFile
            ?: error("Failed to create HexpatPsiFile for ${virtualFile.path}")
        files[virtualFile] = psi
        return psi
    }

    override fun findFile(file: VirtualFile): PsiFile? {
        files[file]?.let { return it }
        val name = file.name.lowercase()
        return if (
            name.endsWith(".hexpat") || name.endsWith(".pat") || name.endsWith(".hexinc")
        ) {
            open(file)
        } else {
            null
        }
    }

    override fun findViewProvider(file: VirtualFile): FileViewProvider? =
        findFile(file)?.viewProvider
}

fun parseHexpatAst(source: String): ASTNode {
    HexpatTestFixture.application
    val definition = HexpatTestFixture.parserDefinition
    val builder = PsiBuilderFactory.getInstance()
        .createBuilder(definition, definition.createLexer(null), source)
    return definition.createParser(null).parse(definition.fileNodeType, builder)
}

fun parseHexpat(source: String): PsiFile = HexpatTestFixture.createFile(source)

fun PsiElement.allIdentifiers(name: String? = null): List<HexpatIdentifier> =
    Trees.getDescendants(this)
        .filterIsInstance<HexpatIdentifier>()
        .filter { name == null || it.text == name }

fun PsiElement.declarations(name: String? = null): List<HexpatNamedPsiNode> =
    Trees.getDescendants(this)
        .filterIsInstance<HexpatNamedPsiNode>()
        .filter { name == null || it.name == name }

fun PsiElement.referencingIdentifiers(target: PsiElement): List<HexpatIdentifier> =
    allIdentifiers().filter { identifier ->
        identifier.reference?.resolve() == target
    }
