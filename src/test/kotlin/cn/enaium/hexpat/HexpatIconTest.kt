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

import cn.enaium.hexpat.highlighting.HexpatColorSettingsPage
import cn.enaium.hexpat.psi.HexpatPsiFile
import com.intellij.icons.AllIcons
import com.intellij.util.SVGLoader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage

class HexpatIconTest {
    @Test
    fun `ships ImHex logo as plugin and file icon`() {
        val icon = HexpatIcons.FILE
        assertNotNull(icon)
        assertSame(icon, HexpatFileType.getIcon())
        assertSame(icon, HexpatColorSettingsPage().icon)
        assertSame(icon, (parseHexpat("") as HexpatPsiFile).getIcon(0))

        val pluginIcon = HexpatIcons::class.java.getResource("/META-INF/pluginIcon.svg")
        assertNotNull(pluginIcon)
        val fileIcon = HexpatIcons::class.java.getResource("/icons/imhex.svg")
        assertNotNull(fileIcon)

        for ((resource, expectedSize) in listOf(pluginIcon!! to 64, fileIcon!! to 16)) {
            val image = SVGLoader.load(resource, 1f) as BufferedImage
            assertEquals(expectedSize, image.width, resource.path)
            assertEquals(expectedSize, image.height, resource.path)
            var opaquePixels = 0
            for (x in 0 until image.width) {
                for (y in 0 until image.height) {
                    if (image.getRGB(x, y) ushr 24 != 0) opaquePixels++
                }
            }
            assertTrue(opaquePixels > 0, "SVG resource ${resource.path} rendered no pixels")
        }
    }

    @Test
    fun `maps declarations to IntelliJ platform node icons`() {
        val file = parseHexpat(
            """
                struct Box<T> {
                    T value;
                };
                struct Header {
                    u32 magic;
                };
                enum Kind : u8 {
                    One,
                };
                using Alias = u32;
                namespace NS {
                    fn helper(u32 param) {
                        u32 local = param;
                        return local;
                    };
                };
                fn process(u32 input) {
                    u32 local = input;
                    return local;
                };
                u32 global = 1;
            """.trimIndent(),
        )

        assertSame(AllIcons.Nodes.Word, HexpatIcons.KEYWORD)
        assertSame(AllIcons.Nodes.Class, HexpatIcons.forDeclaration(file.declarations("Box").single()))
        assertSame(AllIcons.Nodes.Type, HexpatIcons.forDeclaration(file.declarations("T").single()))
        assertSame(AllIcons.Nodes.Field, HexpatIcons.forDeclaration(file.declarations("value").single()))
        assertSame(AllIcons.Nodes.Class, HexpatIcons.forDeclaration(file.declarations("Header").single()))
        assertSame(AllIcons.Nodes.Field, HexpatIcons.forDeclaration(file.declarations("magic").single()))
        assertSame(AllIcons.Nodes.Enum, HexpatIcons.forDeclaration(file.declarations("Kind").single()))
        assertSame(AllIcons.Nodes.Constant, HexpatIcons.forDeclaration(file.declarations("One").single()))
        assertSame(AllIcons.Nodes.Alias, HexpatIcons.forDeclaration(file.declarations("Alias").single()))
        assertSame(AllIcons.Nodes.Package, HexpatIcons.forDeclaration(file.declarations("NS").single()))
        assertSame(AllIcons.Nodes.Function, HexpatIcons.forDeclaration(file.declarations("helper").single()))
        assertSame(AllIcons.Nodes.Function, HexpatIcons.forDeclaration(file.declarations("process").single()))
        assertSame(AllIcons.Nodes.Parameter, HexpatIcons.forDeclaration(file.declarations("param").single()))
        assertSame(AllIcons.Nodes.Parameter, HexpatIcons.forDeclaration(file.declarations("input").single()))
        for (local in file.declarations("local")) {
            assertSame(AllIcons.Nodes.Variable, HexpatIcons.forDeclaration(local))
        }
        assertSame(AllIcons.Nodes.Gvariable, HexpatIcons.forDeclaration(file.declarations("global").single()))

        val header = file.declarations("Header").single()
        assertSame(AllIcons.Nodes.Class, header.getIcon(0))
    }
}
