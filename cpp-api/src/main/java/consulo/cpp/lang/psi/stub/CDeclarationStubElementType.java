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
import consulo.cpp.lang.psi.CPsiEnum;
import consulo.cpp.lang.psi.CPsiInitializerList;
import consulo.cpp.lang.psi.resolve.CDeclarationKind;
import consulo.cpp.preprocessor.psi.CPreprocessorElementTypes;
import consulo.language.impl.psi.ForeignLeafPsiElement;
import consulo.language.psi.OuterLanguageElement;
import consulo.language.psi.PsiComment;
import consulo.language.psi.PsiWhiteSpace;
import consulo.cpp.lang.psi.CPsiNameElementOwner;
import consulo.cpp.lang.psi.CPsiSuperClass;
import consulo.cpp.lang.psi.CPsiSuperClassList;
import consulo.cpp.lang.psi.CPsiTypeRef;
import consulo.cpp.lang.psi.CPsiNamespaceDeclaration;
import consulo.cpp.lang.psi.CPsiTokens;
import consulo.cpp.lang.psi.resolve.CDeclarations;
import consulo.cpp.lang.psi.resolve.CNameResolver;
import consulo.cpp.lang.psi.resolve.CTemplates;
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
import java.util.ArrayList;
import java.util.List;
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
            | (CDeclarations.isConstant(psi) ? CDeclarationStub.CONSTANT : 0)
            | (using == CDeclarations.Using.DIRECTIVE ? CDeclarationStub.USING_DIRECTIVE : 0)
            | (using == CDeclarations.Using.DECLARATION ? CDeclarationStub.USING_DECLARATION : 0)
            | (using == CDeclarations.Using.ALIAS ? CDeclarationStub.USING_ALIAS : 0)
            | (CDeclarations.isConcept(psi) ? CDeclarationStub.CONCEPT : 0)
            | (psi instanceof CPsiEnum enumElement && CDeclarations.isScopedEnum(enumElement) ? CDeclarationStub.SCOPED_ENUM : 0)
            | (psi instanceof CPsiNamespaceDeclaration && CDeclarations.isInlineNamespace(psi) ? CDeclarationStub.INLINE_NAMESPACE : 0)
            | (CDeclarations.isAggregate(psi) && CDeclarations.hasBody(psi) ? CDeclarationStub.HAS_BODY : 0)
            | (!CTemplates.parametersOf(psi).isEmpty() ? CDeclarationStub.TEMPLATE : 0);
        // a using-declaration is named after what it brings in: name of using ns::name;
        if (using == CDeclarations.Using.DECLARATION) {
            name = CDeclarations.introducedName(psi);
        }
        String target = using == CDeclarations.Using.DIRECTIVE || using == CDeclarations.Using.DECLARATION ? CNameResolver.nameChainOf(psi).text() : null;
        if (psi instanceof CPsiNamespaceDeclaration) {
            // namespace alias = a::b;
            CNameResolver.NameChain aliased = CNameResolver.namespaceAliasTarget(psi);
            if (aliased != null) {
                target = aliased.text();
            }
        }
        if (CDeclarations.isTypeAlias(psi)) {
            // typedef FUnixPlatformTypes FPlatformTypes;
            CPsiTypeRef typeRef = CDeclarations.typeRefOf(psi);
            if (typeRef != null) {
                target = CNameResolver.nameChainOf(typeRef).text();
            }
        }
        List<String> bases = new ArrayList<>();
        CPsiSuperClassList superClassList = CDeclarations.isAggregate(psi) ? CDeclarations.childOfType(psi, CPsiSuperClassList.class) : null;
        if (superClassList != null) {
            for (CPsiSuperClass superClass : superClassList.getSuperClasses()) {
                String base = CNameResolver.nameChainOf(superClass).text();
                if (base != null) {
                    bases.add(base);
                }
            }
        }
        CDeclarationKind kind = CDeclarations.kindOf(psi);
        String declarationText = kind == CDeclarationKind.VARIABLE || kind == CDeclarationKind.FUNCTION ? declarationText(psi) : null;
        return new CDeclarationStub(parentStub, this, name, qualifierOf(psi), flags, psi.getTextOffset(), target, bases, declarationText,
            CTemplates.headsText(psi));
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
        out.writeVarInt(stub.getNameOffset() + 1);
        out.writeName(stub.getTarget());
        out.writeVarInt(stub.getBases().size());
        for (String base : stub.getBases()) {
            out.writeName(base);
        }
        out.writeUTFFast(stub.getDeclarationText() == null ? "" : stub.getDeclarationText());
        out.writeUTFFast(stub.getTemplateHeads() == null ? "" : stub.getTemplateHeads());
    }

    @Override
    public CDeclarationStub deserialize(StubInputStream in, StubElement parentStub) throws IOException {
        String name = in.readNameString();
        String qualifier = in.readNameString();
        int flags = in.readVarInt();
        int nameOffset = in.readVarInt() - 1;
        String target = in.readNameString();
        int baseCount = in.readVarInt();
        List<String> bases = new ArrayList<>(baseCount);
        for (int i = 0; i < baseCount; i++) {
            bases.add(in.readNameString());
        }
        String declarationText = in.readUTFFast();
        String templateHeads = in.readUTFFast();
        return new CDeclarationStub(parentStub, this, name, qualifier, flags, nameOffset, target, bases, declarationText.isEmpty() ? null : declarationText,
            templateHeads.isEmpty() ? null : templateHeads);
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

    /**
     * The declaration as the parser saw it - the tokens its macros expanded to, not the macros - from its type to the
     * end of its declarator: not its body, its initializer, nor the initializers of a constructor. A declarator after a
     * comma, {@code b} of {@code int a, b;}, gets the type of the first.
     */
    @RequiredReadAction
    private static @Nullable String declarationText(PsiElement declaration) {
        StringBuilder builder = new StringBuilder();
        if (CDeclarations.childOfType(declaration, CPsiTypeRef.class) == null) {
            CPsiTypeRef typeRef = CDeclarations.typeRefOf(declaration);
            if (typeRef != null) {
                CDeclarations.appendExpandedTokens(typeRef.getNode(), builder);
            }
        }
        boolean parameters = false;
        for (ASTNode child = declaration.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            IElementType type = child.getElementType();
            if (type == CElementTypes.CODE_BLOCK || type == CPsiTokens.EQ || type == CPsiTokens.SEMICOLON || type == CPsiTokens.LBRACE
                || child.getPsi() instanceof CPsiInitializerList || parameters && type == CPsiTokens.COLON) {
                break;
            }
            if (type == CElementTypes.PARAMETER_LIST) {
                parameters = true;
            }
            CDeclarations.appendExpandedTokens(child, builder);
        }
        String text = builder.toString().trim();
        return text.isEmpty() ? null : text;
    }

}
