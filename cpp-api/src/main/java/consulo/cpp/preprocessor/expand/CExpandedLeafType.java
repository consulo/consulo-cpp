/*
 * Copyright 2013-2026 consulo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package consulo.cpp.preprocessor.expand;

import consulo.language.ast.ASTNode;
import consulo.language.ast.ICustomParsingType;
import consulo.language.ast.IElementType;
import consulo.language.impl.ast.ForeignLeafType;
import consulo.language.util.CharTable;

/**
 * The type of a token a macro expanded to - a new one for every token of every expansion. Its leaf is built by the
 * builder asking it, as {@link ICustomParsingType}: else the builder would go through the platform's leaf factories,
 * which keep, for each element type asked about, the factory of its leaves - and with a new type for every token of
 * every expanded file, that table would grow without end.
 *
 * @author VISTALL
 * @since 2026-11-29
 */
public class CExpandedLeafType extends ForeignLeafType implements ICustomParsingType {
    public CExpandedLeafType(IElementType delegate, CharSequence value) {
        super(delegate, value);
    }

    @Override
    public ASTNode parse(CharSequence text, CharTable table) {
        return createLeafNode(text);
    }
}
