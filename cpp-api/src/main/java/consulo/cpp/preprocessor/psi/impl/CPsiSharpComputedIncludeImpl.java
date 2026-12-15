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
package consulo.cpp.preprocessor.psi.impl;

import consulo.annotation.access.RequiredReadAction;
import consulo.cpp.lang.psi.impl.CPsiElementBaseImpl;
import consulo.cpp.preprocessor.psi.CPreprocessorTokenTypes;
import consulo.cpp.preprocessor.psi.CPsiSharpComputedInclude;
import consulo.language.ast.ASTNode;

/**
 * @author VISTALL
 * @since 2026-12-15
 */
public class CPsiSharpComputedIncludeImpl extends CPsiElementBaseImpl implements CPsiSharpComputedInclude {
    public CPsiSharpComputedIncludeImpl(ASTNode node) {
        super(node);
    }

    @RequiredReadAction
    @Override
    public String getIncludeTokens() {
        ASTNode keyword = getNode().findChildByType(CPreprocessorTokenTypes.S_INCLUDE_KEYWORD);
        StringBuilder builder = new StringBuilder();
        for (ASTNode child = keyword == null ? getNode().getFirstChildNode() : keyword.getTreeNext(); child != null; child = child.getTreeNext()) {
            builder.append(child.getChars());
        }
        // a line continued by a backslash
        return builder.toString().replace("\\\r\n", " ").replace("\\\n", " ").trim();
    }
}
