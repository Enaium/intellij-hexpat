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

package cn.enaium.hexpat.lang

import cn.enaium.hexpat.HexpatElementTypes
import com.intellij.lang.BracePair
import com.intellij.lang.PairedBraceMatcher
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType

class HexpatBraceMatcher : PairedBraceMatcher {
    private val bracePairs: Array<BracePair> by lazy {
        val factory = HexpatElementTypes.factory
        fun token(name: String): IElementType =
            factory.getTokenIElementType(name) ?: error("Missing hexpat token '$name'")
        arrayOf(
            BracePair(token("("), token(")"), false),
            BracePair(token("["), token("]"), false),
            BracePair(token("{"), token("}"), true),
        )
    }

    override fun getPairs(): Array<BracePair> = bracePairs

    override fun isPairedBracesAllowedBeforeType(lbraceType: IElementType, contextType: IElementType?): Boolean = true

    override fun getCodeConstructStart(file: PsiFile?, openingBraceOffset: Int): Int = openingBraceOffset
}
