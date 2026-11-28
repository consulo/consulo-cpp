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
package consulo.cpp.lang.psi.stub;

import consulo.annotation.access.RequiredReadAction;
import consulo.cpp.lang.CLanguage;
import consulo.cpp.lang.psi.CElementTypes;
import consulo.cpp.lang.psi.CPsiDoubleColonTypeRef;
import consulo.cpp.lang.psi.CPsiNameElementOwner;
import consulo.cpp.lang.psi.CPsiTokens;
import consulo.cpp.lang.psi.resolve.CDeclarations;
import consulo.language.ast.ASTNode;
import consulo.language.ast.IElementType;
import consulo.language.ast.IElementTypeAsPsiFactory;
import consulo.language.psi.PsiElement;
import consulo.language.psi.stub.IStubElementType;
import consulo.language.psi.stub.IndexSink;
import consulo.language.psi.stub.StubElement;
import consulo.language.psi.stub.StubInputStream;
import consulo.language.psi.stub.StubOutputStream;
import consulo.language.psi.util.PsiTreeUtil;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The element type of a declaration kept in the stubs, and indexed by its name: a type - a class, a struct, an enum, a
 * typedef, a {@code using} alias - for Go to Class, any for Go to Symbol. A declaration in a function body has no stub;
 * a forward declaration has one, but is not indexed.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public class CDeclarationStubElementType extends IStubElementType<CDeclarationStub, CPsiNameElementOwner> implements IElementTypeAsPsiFactory {
    private final Function<ASTNode, ? extends CPsiNameElementOwner> myAstFactory;
    private final BiFunction<CDeclarationStub, IStubElementType, ? extends CPsiNameElementOwner> myStubFactory;
    private final boolean myType;
    private final boolean myContainer;

    /**
     * @param type      whether it declares a type, for Go to Class
     * @param container whether its name qualifies the declarations in it - a namespace, a class
     */
    public CDeclarationStubElementType(String debugName,
                                       Function<ASTNode, ? extends CPsiNameElementOwner> astFactory,
                                       BiFunction<CDeclarationStub, IStubElementType, ? extends CPsiNameElementOwner> stubFactory,
                                       boolean type,
                                       boolean container) {
        super(debugName, CLanguage.INSTANCE);
        myAstFactory = astFactory;
        myStubFactory = stubFactory;
        myType = type;
        myContainer = container;
    }

    public boolean isType() {
        return myType;
    }

    public boolean isContainer() {
        return myContainer;
    }

    @Override
    public PsiElement createElement(ASTNode node) {
        return myAstFactory.apply(node);
    }

    @Override
    public CPsiNameElementOwner createPsi(CDeclarationStub stub) {
        return myStubFactory.apply(stub, this);
    }

    @RequiredReadAction
    @Override
    public CDeclarationStub createStub(CPsiNameElementOwner psi, StubElement parentStub) {
        String name = psi.getName();
        CDeclarations.Using using = CDeclarations.usingOf(psi);
        boolean type = myType || using == CDeclarations.Using.ALIAS;
        // a class, a struct, a union or an enum without a body is declared elsewhere
        boolean forward = myType && myContainer && psi.getNode().findChildByType(CPsiTokens.LBRACE) == null;
        boolean brought = using == CDeclarations.Using.DIRECTIVE || using == CDeclarations.Using.DECLARATION;
        int flags = (type ? CDeclarationStub.TYPE : 0) | (name != null && !name.isEmpty() && !forward && !brought ? CDeclarationStub.INDEXED : 0)
            | CDeclarationStub.accessFlags(CDeclarations.accessOf(psi))
            | (CDeclarations.isStatic(psi) ? CDeclarationStub.STATIC : 0)
            | (CDeclarations.isConstant(psi) ? CDeclarationStub.CONSTANT : 0);
        return new CDeclarationStub(parentStub, this, name, qualifierOf(psi), flags);
    }

    /**
     * Only declarations outside function bodies: those in one are not seen from other files.
     */
    @Override
    public boolean shouldCreateStub(ASTNode node) {
        for (ASTNode parent = node.getTreeParent(); parent != null; parent = parent.getTreeParent()) {
            IElementType type = parent.getElementType();
            if (type == CElementTypes.CODE_BLOCK) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String getExternalId() {
        return "cpp." + toString();
    }

    @Override
    public void serialize(CDeclarationStub stub, StubOutputStream out) throws IOException {
        out.writeName(stub.getName());
        out.writeName(stub.getQualifier());
        out.writeVarInt(stub.getFlags());
    }

    @Override
    public CDeclarationStub deserialize(StubInputStream in, StubElement parentStub) throws IOException {
        String name = in.readNameString();
        String qualifier = in.readNameString();
        int flags = in.readVarInt();
        return new CDeclarationStub(parentStub, this, name, qualifier, flags);
    }

    @Override
    public void indexStub(CDeclarationStub stub, IndexSink sink) {
        String name = stub.getName();
        if (name == null || !stub.isIndexed()) {
            return;
        }
        sink.occurrence(CStubIndexKeys.SYMBOL_BY_NAME, name);
        if (stub.isType()) {
            sink.occurrence(CStubIndexKeys.TYPE_BY_NAME, name);
        }
    }

    /**
     * {@code A::B} of {@code void A::B::run()}: the qualifier the name is written with.
     */
    @RequiredReadAction
    public static @Nullable String qualifierOf(PsiElement psi) {
        CPsiDoubleColonTypeRef qualifier = PsiTreeUtil.getChildOfType(psi, CPsiDoubleColonTypeRef.class);
        if (qualifier == null) {
            return null;
        }
        String text = qualifier.getText().replaceAll("\\s+", "");
        return text.endsWith("::") ? text.substring(0, text.length() - 2) : text;
    }
}
