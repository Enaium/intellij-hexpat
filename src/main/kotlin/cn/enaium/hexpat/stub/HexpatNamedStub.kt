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

import cn.enaium.hexpat.psi.HexpatNamedPsiNode
import cn.enaium.treesitter.stub.TreeSitterStubElementType
import com.intellij.psi.stubs.IStubElementType
import com.intellij.psi.stubs.NamedStub
import com.intellij.psi.stubs.StubBase
import com.intellij.psi.stubs.StubElement

class HexpatNamedStub(
    parentStub: StubElement<*>?,
    elementType: IStubElementType<HexpatNamedStub, HexpatNamedPsiNode>,
    private val nameText: String?,
    val qualifiedName: String? = null,
) : StubBase<HexpatNamedPsiNode>(parentStub, elementType), NamedStub<HexpatNamedPsiNode> {
    override fun getName(): String? = nameText

    val declarationNodeType: String?
        get() = (stubType as? TreeSitterStubElementType<*, *>)?.nodeType
}
