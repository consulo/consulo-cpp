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
import consulo.annotation.access.RequiredWriteAction;
import consulo.content.scope.SearchScope;
import consulo.cpp.lang.psi.CPsiNameElementOwner;
import consulo.cpp.lang.psi.resolve.CDeclarations;
import consulo.cpp.lang.psi.stub.CDeclarationStub;
import consulo.cpp.lang.psi.stub.CDeclarationStubElementType;
import consulo.language.ast.ASTNode;
import consulo.language.icon.IconDescriptorUpdater;
import consulo.language.icon.IconDescriptorUpdaters;
import consulo.language.impl.psi.SourceTreeToPsiMap;
import consulo.language.impl.psi.stub.StubBasedPsiElementBase;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.stub.IStubElementType;
import consulo.language.util.IncorrectOperationException;
import consulo.navigation.ItemPresentation;
import consulo.localize.LocalizeValue;
import consulo.ui.image.Image;
import org.jspecify.annotations.Nullable;

/**
 * A named declaration of the C tree kept in the stubs: its name and where it is come of the stub while the file is not
 * parsed - for Go to Class, Go to Symbol and the project view - and all else of the tree.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public class CPsiNamedStubElementImpl extends StubBasedPsiElementBase<CDeclarationStub> implements CPsiNameElementOwner {
    public CPsiNamedStubElementImpl(ASTNode node) {
        super(node);
    }

    public CPsiNamedStubElementImpl(CDeclarationStub stub, IStubElementType nodeType) {
        super(stub, nodeType);
    }

    /**
     * The parent in the tree: a member's stub parent is its class, its tree parent the access section it is in, and
     * resolve walks the tree - while the file is parsed.
     */
    @RequiredReadAction
    @Override
    public PsiElement getParent() {
        // of the stubs while the file is not parsed: the class of a member - the access section it is in has no stub,
        // and scopes look through sections
        if (getStub() != null) {
            return super.getParent();
        }
        return SourceTreeToPsiMap.treeElementToPsi(getNode().getTreeParent());
    }

    @RequiredReadAction
    @Override
    public @Nullable PsiElement getNameIdentifier() {
        return CDeclarations.nameIdentifier(this);
    }

    @RequiredReadAction
    @Override
    public @Nullable String getName() {
        CDeclarationStub stub = getGreenStub();
        if (stub != null) {
            return stub.getName();
        }
        PsiElement identifier = getNameIdentifier();
        return identifier == null ? null : identifier.getText();
    }

    @RequiredWriteAction
    @Override
    public PsiElement setName(String name) throws IncorrectOperationException {
        return CPsiNamedElementBaseImpl.rename(this, name);
    }

    @RequiredReadAction
    @Override
    public int getTextOffset() {
        // of the stub while the file is not parsed: navigation opens the file there without building its tree
        CDeclarationStub stub = getStub();
        if (stub != null && stub.getNameOffset() >= 0) {
            return stub.getNameOffset();
        }
        return CDeclarationPsi.textOffset(this, getNameIdentifier(), super.getTextOffset());
    }

    @RequiredReadAction
    @Override
    public SearchScope getUseScope() {
        return CDeclarationPsi.useScope(this, super.getUseScope());
    }

    /**
     * The name, and the namespaces and classes it is in.
     */
    @Override
    public ItemPresentation getPresentation() {
        return new ItemPresentation() {
            @Override
            public LocalizeValue getPresentableText() {
                String name = getName();
                return name == null ? LocalizeValue.empty() : LocalizeValue.of(name);
            }

            @Override
            public @Nullable String getLocationString() {
                String container = containerName();
                return container.isEmpty() ? getContainingFile().getName() : container;
            }

            @Override
            @RequiredReadAction
            public @Nullable Image getIcon() {
                return IconDescriptorUpdaters.getIcon(CPsiNamedStubElementImpl.this, 0);
            }
        };
    }

    /**
     * The namespaces and classes around, and the qualifier: {@code ns::Outer} of {@code ns::Outer::run}.
     */
    @RequiredReadAction
    public String containerName() {
        CDeclarationStub stub = getGreenStub();
        if (stub != null) {
            return stub.getContainerName();
        }
        StringBuilder builder = new StringBuilder();
        for (PsiElement parent = getParent(); parent != null && !(parent instanceof PsiFile); parent = parent.getParent()) {
            if (parent instanceof CPsiNamedStubElementImpl named && named.getElementType() instanceof CDeclarationStubElementType type
                && type.isContainer() && named.getName() != null) {
                builder.insert(0, builder.length() == 0 ? named.getName() : named.getName() + "::");
            }
        }
        String qualifier = CDeclarationStubElementType.qualifierOf(this);
        if (qualifier != null && !qualifier.isEmpty()) {
            if (builder.length() > 0) {
                builder.append("::");
            }
            builder.append(qualifier);
        }
        return builder.toString();
    }

    /**
     * The text once the file is parsed, else the name: list renderers - Go to Class - show an element by it, and the
     * text of an element of the stubs would parse its file.
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + ": " + (getStub() != null ? getName() : getText());
    }
}
