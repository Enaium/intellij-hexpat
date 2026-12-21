package cn.enaium.hexpat

import cn.enaium.hexpat.completion.HexpatParameterInfo
import cn.enaium.hexpat.completion.HexpatQualifiedCompletion
import cn.enaium.hexpat.editor.HexpatIndentation
import cn.enaium.hexpat.folding.HexpatFoldingBuilder
import cn.enaium.hexpat.formatting.HexpatFormattingBlock
import cn.enaium.hexpat.formatting.HexpatFormattingRules
import com.intellij.formatting.ChildAttributes
import com.intellij.formatting.Formatter
import com.intellij.formatting.FormatterImpl
import com.intellij.formatting.Indent
import cn.enaium.hexpat.inspection.HexpatDuplicateDeclarations
import cn.enaium.hexpat.psi.HexpatMacroDefinition
import cn.enaium.hexpat.resolve.HexpatMacros
import cn.enaium.hexpat.resolve.HexpatResolver
import cn.enaium.hexpat.resolve.HexpatTypeInference
import cn.enaium.hexpat.structure.HexpatStructureViewElement
import cn.enaium.hexpat.structure.HexpatStructureViewFactory
import com.intellij.mock.MockDocument
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HexpatLanguageServicesTest {
    @Test
    fun `formatting spacing rules normalize blocks and operators`() {
        val blockStart = HexpatFormattingRules.rule("block", "{", "u32")!!
        assertEquals(0, blockStart.spaces)
        assertEquals(1, blockStart.minLineFeeds)

        val blockEnd = HexpatFormattingRules.rule("block", "u32 value;", "}")!!
        assertEquals(0, blockEnd.spaces)
        assertEquals(1, blockEnd.minLineFeeds)

        val assignment = HexpatFormattingRules.rule("assignment_statement", "=", "1")!!
        assertEquals(1, assignment.spaces)
        val comma = HexpatFormattingRules.rule("parameter_list", ",", "u32")!!
        assertEquals(1, comma.spaces)
        val callParen = HexpatFormattingRules.rule("call_expression", "foo", "(")!!
        assertEquals(0, callParen.spaces)
        val controlParen = HexpatFormattingRules.rule("if_statement", "if", "(")!!
        assertEquals(1, controlParen.spaces)
        val namespaceSeparator = HexpatFormattingRules.rule("qualified_identifier", "std", "::")!!
        assertEquals(0, namespaceSeparator.spaces)
        val unary = HexpatFormattingRules.rule("unary_expression", "!", "flag")!!
        assertEquals(0, unary.spaces)
    }

    @Test
    fun `formatter child attributes do not delegate past a missing previous child`() {
        HexpatTestFixture.application.registerService(Formatter::class.java, FormatterImpl())
        val root = HexpatFormattingBlock(
            parseHexpatAst("fn main() {\n    u32 value;\n};\n"),
            null,
            Indent.getNoneIndent(),
        )
        var checkedLeaves = 0
        var checkedComposite = 0
        fun visit(block: HexpatFormattingBlock) {
            val children = block.subBlocks.filterIsInstance<HexpatFormattingBlock>()
            if (children.isEmpty()) {
                checkedLeaves++
                val attributes = block.getChildAttributes(0)
                assertFalse(
                    attributes === ChildAttributes.DELEGATE_TO_PREV_CHILD,
                    "leaf ${block.textRange} must not delegate to previous child",
                )
            } else {
                checkedComposite++
                val attributes = block.getChildAttributes(0)
                assertFalse(
                    attributes === ChildAttributes.DELEGATE_TO_PREV_CHILD,
                    "block ${block.textRange} must not delegate at index 0",
                )
            }
            children.forEach(::visit)
        }
        visit(root)
        assertTrue(checkedLeaves > 0)
        assertTrue(checkedComposite > 0)
    }

    @Test
    fun `new line indentation follows braces and doc comments`() {
        HexpatTestFixture.application
        val blockDocument = MockDocument().apply { replaceText("fn main() {\n", 0) }
        val blockIndent = HexpatIndentation.forNewLine(blockDocument, blockDocument.textLength, 4)!!
        assertEquals("    ", blockIndent.fullPrefix)

        val closeDocument = MockDocument().apply { replaceText("fn main() {\n    }\n", 0) }
        val closeOffset = closeDocument.text.indexOf('}')
        val closeIndent = HexpatIndentation.forNewLine(closeDocument, closeOffset, 4)!!
        assertEquals("", closeIndent.fullPrefix)

        val docComment = MockDocument().apply { replaceText("/**\n", 0) }
        val docIndent = HexpatIndentation.forNewLine(docComment, docComment.textLength, 4)!!
        assertEquals(" * ", docIndent.fullPrefix)

        val nestedDoc = MockDocument().apply { replaceText("/**\n    * text\n", 0) }
        val nestedIndent = HexpatIndentation.forNewLine(nestedDoc, nestedDoc.textLength, 4)!!
        assertEquals("    * ", nestedIndent.fullPrefix)
    }

    @Test
    fun `structure view exposes top level and struct members`() {
        val file = parseHexpat(
            """
            struct Header {
                u32 magic;
                u16 version;
            };
            fn main() {
                return 1;
            };
            """.trimIndent(),
        )
        assertNotNull(HexpatStructureViewFactory().getStructureViewBuilder(file))
        val root = HexpatStructureViewElement(file)
        val topLevel = root.children.mapNotNull { element ->
            ((element as HexpatStructureViewElement).value as? cn.enaium.hexpat.psi.HexpatNamedPsiNode)?.name
        }
        assertEquals(listOf("Header", "main"), topLevel)
        val header = root.children.first() as HexpatStructureViewElement
        val fields = header.children.mapNotNull { element ->
            ((element as HexpatStructureViewElement).value as? cn.enaium.hexpat.psi.HexpatNamedPsiNode)?.name
        }
        assertEquals(listOf("magic", "version"), fields)
        val function = root.children.last() as HexpatStructureViewElement
        assertTrue(function.children.isEmpty())
    }

    @Test
    fun `folding builder folds blocks and comments`() {
        val file = parseHexpat(
            """
            /* multi
               line */
            fn main() {
                return 1;
            };
            """.trimIndent(),
        )
        val document = MockDocument().apply { replaceText(file.text, 0) }
        val regions = HexpatFoldingBuilder().buildFoldRegions(file, document, false)
        assertTrue(regions.isNotEmpty())
        val placeholders = regions.mapNotNull { it.placeholderText ?: HexpatFoldingBuilder().getPlaceholderText(it.element) }
        assertTrue(placeholders.any { it == "{...}" })
        assertTrue(placeholders.any { it == "/*...*/" })
    }

    @Test
    fun `duplicate declarations are detected per scope`() {
        val file = parseHexpat(
            """
            struct Header {
                u32 value;
                u32 value;
            };
            fn main() {
                u32 local;
                u32 local;
            };
            """.trimIndent(),
        )
        val duplicates = HexpatDuplicateDeclarations.find(file)
        assertEquals(listOf("value", "local"), duplicates.map { it.name })
    }

    @Test
    fun `member resolution uses declared field types`() {
        val file = parseHexpat(
            """
            struct Header {
                u32 magic;
                u16 version;
            };
            fn main() {
                Header header;
                u32 value = header.magic;
                return value;
            };
            """.trimIndent(),
        )
        val field = file.declarations("magic").first()
        val usage = file.allIdentifiers("magic").first { it !== field.nameIdentifier }
        assertSame(field, usage.reference?.resolve())
        assertEquals("u32", HexpatTypeInference.declaredTypeName(field))
        assertEquals("Header", HexpatTypeInference.typeNameOfExpression(usage.parent?.firstChild ?: usage))
    }

    @Test
    fun `member resolution follows type aliases`() {
        val file = parseHexpat(
            """
            struct Header {
                u32 magic;
            };
            using HeaderAlias = Header;
            fn main() {
                HeaderAlias header;
                u32 value = header.magic;
                return value;
            };
            """.trimIndent(),
        )
        val field = file.declarations("magic").first()
        val usage = file.allIdentifiers("magic").first { it !== field.nameIdentifier }
        assertSame(field, usage.reference?.resolve())
    }

    @Test
    fun `qualified completion resolves a struct member scope`() {
        val source = "struct Header {\n    u32 magic;\n};\nfn main() {\n    Header h;\n    h."
        val file = parseHexpat(source)
        val context = HexpatQualifiedCompletion.detect(file, source.length)
        assertNotNull(context)
        val owner = context!!.owner
        assertNotNull(owner)
        val members = HexpatResolver.membersOf(owner!!).mapNotNull { it.name }
        assertEquals(listOf("magic"), members)
        assertEquals("", context.prefix)
    }

    @Test
    fun `qualified completion resolves namespace members from imported files`() {
        val files = HexpatTestFixture.createFileTree(
            mapOf(
                "main.hexpat" to "import std.mem;\nfn main() {\n    std::mem::",
                "std/mem.hexpat" to """
                    namespace auto std::mem {
                        struct Endian {};
                    };
                """.trimIndent(),
            ),
        )
        val file = files.getValue("main.hexpat")
        val context = HexpatQualifiedCompletion.detect(file, file.textLength)
        assertNotNull(context)
        val owner = context!!.owner
        assertNotNull(owner)
        val members = HexpatResolver.membersOf(owner!!).mapNotNull { it.name }
        assertEquals(listOf("Endian"), members)
    }

    @Test
    fun `qualified completion resolves members through import aliases`() {
        val files = HexpatTestFixture.createFileTree(
            mapOf(
                "main.hexpat" to "import std.ctype as c;\nfn main() {\n    c::",
                "std/ctype.hexpat" to """
                    namespace auto std::ctype {
                        fn isdigit(u8 value) {
                            return value;
                        };
                    };
                """.trimIndent(),
            ),
        )
        val file = files.getValue("main.hexpat")
        val context = HexpatQualifiedCompletion.detect(file, file.textLength)
        assertNotNull(context)
        val owner = context!!.owner
        assertNotNull(owner)
        val members = HexpatResolver.membersOf(owner!!).mapNotNull { it.name }
        assertEquals(listOf("isdigit"), members)
    }

    @Test
    fun `member resolution resolves types from qualified imported namespaces`() {
        val files = HexpatTestFixture.createFileTree(
            mapOf(
                "main.hexpat" to """
                    import std.mem;
                    fn main() {
                        std::mem::Endian endian;
                        return endian.Native;
                    };
                """.trimIndent(),
                "std/mem.hexpat" to """
                    namespace auto std::mem {
                        enum Endian : u8 {
                            Native = 0,
                        };
                    };
                """.trimIndent(),
            ),
        )
        val file = files.getValue("main.hexpat")
        val imported = files.getValue("std/mem.hexpat")
        val nativeEntry = imported.declarations("Native").single()
        val usage = file.allIdentifiers("Native").single()
        assertSame(nativeEntry, usage.reference?.resolve())
    }

    @Test
    fun `parameter info extracts function signature and argument index`() {
        val source = """
            fn add(u8 left, u32 right) {
                return left + right;
            };
            fn main() {
                return add(1, 2);
            };
        """.trimIndent()
        val file = parseHexpat(source)
        val callOffset = source.indexOf("add(1, 2)") + "add(1, ".length
        val call = HexpatParameterInfo.findCall(file, callOffset)
        assertNotNull(call)
        val signature = HexpatParameterInfo.signatureFor(call!!)
        assertNotNull(signature)
        assertEquals("add", signature!!.functionName)
        assertEquals(listOf("u8 left", "u32 right"), signature.parameters)
        assertEquals(1, HexpatParameterInfo.parameterIndex("(1, 2)", 4))
    }

    @Test
    fun `macros resolve from define directives`() {
        val file = parseHexpat(
            """
            #define MAGIC 42
            fn main() {
                return MAGIC;
            };
            """.trimIndent(),
        )
        val definitions = HexpatMacros.definitions(file)
        assertTrue(definitions.containsKey("MAGIC"))
        val definition = definitions["MAGIC"]!!.single()
        assertTrue(definition is HexpatMacroDefinition)
        val usage = file.allIdentifiers("MAGIC").single()
        assertSame(definition, usage.reference?.resolve())
        assertFalse(HexpatMacros.definitions(file).isEmpty())
    }
}
