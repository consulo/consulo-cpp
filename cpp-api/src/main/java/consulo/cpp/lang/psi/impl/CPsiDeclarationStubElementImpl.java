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
package consulo.cpp.lang.psi.impl;

import consulo.annotation.access.RequiredReadAction;
import consulo.cpp.lang.psi.CPsiDeclaration;
import consulo.cpp.lang.psi.resolve.CScopes;
import consulo.cpp.lang.psi.stub.CDeclarationStub;
import consulo.language.ast.ASTNode;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiReference;
import consulo.language.psi.resolve.PsiScopeProcessor;
import consulo.language.psi.resolve.ResolveState;
import consulo.language.psi.stub.IStubElementType;
import org.jspecify.annotations.Nullable;

/**
 * A declaration kept in the stubs, which processes what it declares for resolve; of a {@code using}, its reference
 * names what it brings in.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public class CPsiDeclarationStubElementImpl extends CPsiNamedStubElementImpl implements CPsiDeclaration {
    public CPsiDeclarationStubElementImpl(ASTNode node) {
        super(node);
    }

    public CPsiDeclarationStubElementImpl(CDeclarationStub stub, IStubElementType nodeType) {
        super(stub, nodeType);
    }

    @RequiredReadAction
    @Override
    public @Nullable PsiReference getReference() {
        return CDeclarationPsi.reference(this);
    }

    @Override
    public boolean processDeclarations(PsiScopeProcessor processor, ResolveState state, @Nullable PsiElement lastParent, PsiElement place) {
        return CScopes.processDeclaration(this, processor, state, lastParent);
    }

    @RequiredReadAction
    @Override
    public PsiReference[] getReferences() {
        return CDeclarationPsi.references(this, getReference());
    }
}
