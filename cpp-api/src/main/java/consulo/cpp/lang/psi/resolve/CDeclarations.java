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
package consulo.cpp.lang.psi.resolve;

import consulo.cpp.lang.psi.*;
import consulo.cpp.lang.psi.impl.CPsiDeclarationImpl;
import consulo.cpp.lang.psi.impl.CPsiNamedStubElementImpl;
import consulo.cpp.lang.psi.stub.CDeclarationStub;
import consulo.language.impl.psi.PsiFileImpl;
import consulo.language.psi.stub.StubElement;
import consulo.language.ast.ASTNode;
import consulo.language.ast.IElementType;
import consulo.cpp.preprocessor.psi.CPreprocessorElementTypes;
import consulo.language.impl.psi.ForeignLeafPsiElement;
import consulo.language.psi.OuterLanguageElement;
import consulo.language.psi.PsiComment;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiWhiteSpace;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What a declaration of the C tree declares: its name, its kind, its type. The tree holds one element per declarator -
 * {@code int a, b;} is two - and the name is the identifier among its own children; the type is the type reference of
 * the first declarator of the run.
 *
 * @author VISTALL
 * @since 2026-11-02
 */
public final class CDeclarations {
    private CDeclarations() {
    }

    /**
     * The three declarations {@code using} starts.
     */
    public enum Using {
        /**
         * {@code using Alias = Type;} - a type, as a typedef is.
         */
        ALIAS,
        /**
         * {@code using namespace ns;} - the members of {@code ns} become visible where it is.
         */
        DIRECTIVE,
        /**
         * {@code using ns::name;} - {@code name} is declared here as what it is there.
         */
        DECLARATION
    }

    /**
     * The stub of a declaration while its file is not parsed: what it tells is answered of it, not of the tree, which
     * would be built for it - another file, a header of the engine, parsed with all it includes.
     */
    public static @Nullable CDeclarationStub stubOf(@Nullable PsiElement element) {
        return element instanceof CPsiNamedStubElementImpl named ? named.getStub() : null;
    }

    public static @Nullable Using usingOf(PsiElement element) {
        if (!(element instanceof CPsiDeclaration) || element.getClass() != CPsiDeclarationImpl.class) {
            return null;
        }
        CDeclarationStub stub = stubOf(element);
        if (stub != null) {
            return stub.is(CDeclarationStub.USING_DIRECTIVE) ? Using.DIRECTIVE
                : stub.is(CDeclarationStub.USING_DECLARATION) ? Using.DECLARATION
                : stub.is(CDeclarationStub.USING_ALIAS) ? Using.ALIAS
                : null;
        }
        ASTNode node = element.getNode();
        ASTNode first = node.getFirstChildNode();
        while (first != null && (first.getPsi() instanceof CPsiModifierList || CPsiTokens.WHITE_SPACE_SET.contains(first.getElementType())
            || first.getPsi() instanceof PsiComment)) {
            first = first.getTreeNext();
        }
        if (first == null || first.getElementType() != CPsiTokens.USING_KEYWORD) {
            return null;
        }
        if (node.findChildByType(CPsiTokens.NAMESPACE_KEYWORD) != null) {
            return Using.DIRECTIVE;
        }
        return node.findChildByType(CPsiTokens.EQ) != null ? Using.ALIAS : Using.DECLARATION;
    }

    /**
     * A typedef or a {@code using Alias = Type;}: a name for a type spelled in its type reference.
     */
    public static boolean isTypeAlias(PsiElement element) {
        return element instanceof CPsiTypeDeclaration || usingOf(element) == Using.ALIAS;
    }

    /**
     * A template parameter - its identifier is the declaration, so it has no children. A declaration of the stubs is not
     * one, and is not parsed to tell.
     */
    public static boolean isTemplateParameter(PsiElement element) {
        return stubOf(element) == null && element.getFirstChild() == null;
    }

    public static @Nullable CDeclarationKind kindOf(PsiElement element) {
        // a template parameter has no children - and no stub: a declaration of the stubs is not one
        if (isTemplateParameter(element)) {
            CTemplates.Parameter parameter = CTemplates.parameterOf(element);
            return parameter == null ? null : parameter.type() ? CDeclarationKind.TYPE : CDeclarationKind.VARIABLE;
        }
        if (element instanceof CPsiLocalVariable || element instanceof CPsiField || element instanceof CPsiDeclarationField
            || element instanceof CPsiParameter || element instanceof CPsiEnumConstant) {
            return CDeclarationKind.VARIABLE;
        }
        if (element instanceof CPsiDeclarationMethod) {
            return CDeclarationKind.FUNCTION;
        }
        if (isAggregate(element) || isTypeAlias(element) || isConcept(element)) {
            return CDeclarationKind.TYPE;
        }
        if (element instanceof CPsiNamespaceDeclaration) {
            return CDeclarationKind.NAMESPACE;
        }
        return null;
    }

    /**
     * {@code template <typename T> concept HasLength = ...;}: named where a type is, {@code template <HasLength T>}.
     */
    public static boolean isConcept(PsiElement element) {
        CDeclarationStub stub = stubOf(element);
        if (stub != null) {
            return stub.is(CDeclarationStub.CONCEPT);
        }
        return element instanceof CPsiDeclaration && element.getNode().findChildByType(CPsiTokens.CONCEPT_KEYWORD) != null;
    }

    /**
     * A class, struct, union or enum - a declaration with members.
     */
    public static boolean isAggregate(PsiElement element) {
        return element instanceof CPsiClass || element instanceof CPsiStructDeclaration || element instanceof CPsiUnionDeclaration
            || element instanceof CPsiEnum;
    }

    /**
     * Whether {@code namespace} is an inline one - {@code inline namespace __cxx11 { }} of libstdc++, written or made by a
     * macro: its members are members of the namespace around it too. The parser leaves a written {@code inline} right
     * before the namespace, and keeps one a macro expanded to as the namespace's first leaf.
     */
    public static boolean isInlineNamespace(PsiElement namespace) {
        CDeclarationStub stub = stubOf(namespace);
        if (stub != null) {
            return stub.is(CDeclarationStub.INLINE_NAMESPACE);
        }
        PsiElement previous = namespace.getPrevSibling();
        while (previous != null && (previous instanceof PsiWhiteSpace || previous instanceof PsiComment)) {
            previous = previous.getPrevSibling();
        }
        if (previous != null && previous.getNode() != null && previous.getNode().getElementType() == CPsiTokens.INLINE_KEYWORD) {
            return true;
        }
        // made by a macro - _GLIBCXX_BEGIN_NAMESPACE_CXX11 - the expanded inline is the namespace's own first leaf
        for (PsiElement child = namespace.getFirstChild(); child != null; child = child.getNextSibling()) {
            IElementType type = child.getNode() == null ? null : child.getNode().getElementType();
            if (type == CPsiTokens.INLINE_KEYWORD) {
                return true;
            }
            if (type == CPsiTokens.NAMESPACE_KEYWORD || type == CPsiTokens.LBRACE) {
                return false;
            }
        }
        return false;
    }

    /**
     * Whether a class, struct, union or enum is defined here - has its body - rather than only declared,
     * {@code class optional;}.
     */
    public static boolean hasBody(PsiElement aggregate) {
        CDeclarationStub stub = stubOf(aggregate);
        if (stub != null) {
            return stub.is(CDeclarationStub.HAS_BODY);
        }
        return aggregate.getNode() != null && aggregate.getNode().findChildByType(CPsiTokens.LBRACE) != null;
    }

    /**
     * {@code declarations} with the definitions of classes before their mere declarations: a name declared ahead and
     * defined later - {@code template <class T> class optional;} then its definition - means the definition, which has
     * the members. The order is kept otherwise.
     */
    public static List<PsiElement> definitionsFirst(List<PsiElement> declarations) {
        if (declarations.size() < 2) {
            return declarations;
        }
        List<PsiElement> definitions = new ArrayList<>(declarations.size());
        List<PsiElement> rest = new ArrayList<>();
        for (PsiElement declaration : declarations) {
            if (kindOf(declaration) == CDeclarationKind.TYPE && !isTypeAlias(declaration) && !hasBody(declaration)) {
                rest.add(declaration);
            }
            else {
                definitions.add(declaration);
            }
        }
        if (rest.isEmpty() || definitions.isEmpty()) {
            return declarations;
        }
        definitions.addAll(rest);
        return definitions;
    }

    /**
     * The identifier naming a declaration, {@code null} for an anonymous one - {@code namespace { }}, {@code struct { } s;},
     * an unnamed parameter. Of a declaration a macro expanded to, it is a leaf of no length in the source.
     */
    public static @Nullable PsiElement nameIdentifier(PsiElement declaration) {
        if (kindOf(declaration) == null) {
            return null;
        }
        if (isTemplateParameter(declaration)) {
            return declaration;
        }
        ASTNode identifier = declaration.getNode().findChildByType(CPsiTokens.IDENTIFIER);
        return identifier == null ? null : identifier.getPsi();
    }

    /**
     * The names of a structured binding, {@code key} and {@code value} of {@code auto& [key, value] = entry}; none for any
     * other declaration. The first is the name of the declaration.
     */
    public static List<PsiElement> bindingNames(PsiElement declaration) {
        if (!(declaration instanceof CPsiLocalVariable)) {
            return List.of();
        }
        ASTNode bracket = declaration.getNode().findChildByType(CPsiTokens.LBRACKET);
        if (bracket == null) {
            return List.of();
        }
        List<PsiElement> names = new ArrayList<>();
        for (ASTNode node = bracket.getTreeNext(); node != null && node.getElementType() != CPsiTokens.RBRACKET; node = node.getTreeNext()) {
            if (node.getElementType() == CPsiTokens.IDENTIFIER) {
                names.add(node.getPsi());
            }
            else if (node.getElementType() != CPsiTokens.COMMA && !CPsiTokens.WHITE_SPACE_SET.contains(node.getElementType())) {
                // an array suffix, int a[3]
                return List.of();
            }
        }
        return names;
    }

    public static @Nullable String nameOf(PsiElement declaration) {
        CDeclarationStub stub = stubOf(declaration);
        if (stub != null) {
            return stub.getName();
        }
        PsiElement identifier = nameIdentifier(declaration);
        return identifier == null ? null : identifier.getText();
    }

    /**
     * The name a declaration makes visible in its scope: its own, or that of the last segment of
     * {@code using ns::name;}.
     */
    public static @Nullable String introducedName(PsiElement declaration) {
        CDeclarationStub stub = stubOf(declaration);
        if (stub != null) {
            return stub.getName();
        }
        if (usingOf(declaration) == Using.DECLARATION) {
            PsiElement last = CNameResolver.nameChainOf(declaration).last();
            return last == null ? null : last.getText();
        }
        return nameOf(declaration);
    }

    /**
     * The type reference of a variable or function: its own, or for a later declarator of {@code int a, b;} that of the
     * first one.
     */
    public static @Nullable CPsiTypeRef typeRefOf(PsiElement declaration) {
        // a declarator after a comma, b of int a, b; - not the next declaration, point_t origin; union { } u;
        boolean afterComma = false;
        for (PsiElement element = declaration; element != null; element = element.getPrevSibling()) {
            if (element != declaration && element.getClass() != declaration.getClass()) {
                if (isDeclaratorSeparator(element)) {
                    afterComma |= element.getNode().getElementType() == CPsiTokens.COMMA;
                    continue;
                }
                return null;
            }
            if (element != declaration && !afterComma) {
                return null;
            }
            afterComma = false;
            for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof CPsiTypeRef typeRef) {
                    return typeRef;
                }
                if (isAggregate(child)) {
                    // struct { ... } a, b;
                    return null;
                }
            }
        }
        return null;
    }

    private static boolean isDeclaratorSeparator(PsiElement element) {
        IElementType type = element.getNode().getElementType();
        return type == CPsiTokens.COMMA || CPsiTokens.WHITE_SPACE_SET.contains(type) || element instanceof PsiComment;
    }

    public static boolean isStatic(PsiElement declaration) {
        CPsiModifierList modifiers = childOfType(declaration, CPsiModifierList.class);
        return modifiers != null && modifiers.hasModifier(CPsiTokens.STATIC_KEYWORD);
    }

    /**
     * Whether a function is a member of a class: declared in its body, or defined outside it with a qualified name which
     * does not name a namespace - {@code void Pawn::Tick()} whose class is in a header counts.
     */
    public static boolean isMemberFunction(PsiElement function) {
        if (function instanceof CPsiImplementingMethod) {
            CPsiDoubleColonTypeRef qualifier = childOfType(function, CPsiDoubleColonTypeRef.class);
            if (qualifier != null) {
                PsiElement owner = CNameResolver.resolveQualifiedOwner(qualifier);
                return !(owner instanceof CPsiNamespaceDeclaration);
            }
        }
        return enclosingAggregate(function) != null;
    }

    /**
     * The class, struct or union a declaration is a member of, through access sections; {@code null} at namespace scope.
     */
    public static @Nullable PsiElement enclosingAggregate(PsiElement declaration) {
        PsiElement parent = declaration.getParent();
        while (parent instanceof CPsiAccessorOwner) {
            parent = parent.getParent();
        }
        return parent != null && isAggregate(parent) && !(parent instanceof CPsiEnum) ? parent : null;
    }

    /**
     * Whether it cannot change: a {@code const} or {@code constexpr} variable - {@code T* const p}, not the pointer to
     * const {@code const T* p} - a {@code const} member function, a {@code final} class or member function.
     */
    public static boolean isConstant(PsiElement declaration) {
        CDeclarationKind kind = kindOf(declaration);
        ASTNode node = declaration.getNode();
        if (kind == CDeclarationKind.TYPE) {
            return hasFinal(node.getFirstChildNode());
        }
        if (kind == CDeclarationKind.FUNCTION) {
            ASTNode parameters = node.findChildByType(CElementTypes.PARAMETER_LIST);
            if (parameters == null) {
                return false;
            }
            for (ASTNode after = parameters.getTreeNext(); after != null; after = after.getTreeNext()) {
                IElementType type = after.getElementType();
                if (type == CPsiTokens.CONST_KEYWORD) {
                    return true;
                }
                if (type == CPsiTokens.LBRACE || type == CPsiTokens.SEMICOLON || type == CPsiTokens.EQ || type == CPsiTokens.COLON) {
                    break;
                }
            }
            return hasFinal(parameters.getTreeNext());
        }
        if (kind != CDeclarationKind.VARIABLE) {
            return false;
        }
        CPsiModifierList modifiers = childOfType(declaration, CPsiModifierList.class);
        if (modifiers != null && modifiers.hasModifier(CPsiTokens.CONSTEXPR_KEYWORD)) {
            return true;
        }
        // the const after the last pointer of the declarator, else the one of the declaration if there is no pointer
        boolean pointer = false;
        boolean constAfterPointer = false;
        for (ASTNode child = node.getFirstChildNode(); child != null; child = child.getTreeNext()) {
            IElementType type = child.getElementType();
            if (type == CPsiTokens.ASTERISK) {
                pointer = true;
                constAfterPointer = false;
            }
            else if (type == CPsiTokens.CONST_KEYWORD && pointer) {
                constAfterPointer = true;
            }
            else if (type == CPsiTokens.IDENTIFIER) {
                break;
            }
        }
        if (pointer) {
            return constAfterPointer;
        }
        return modifiers != null && modifiers.hasModifier(CPsiTokens.CONST_KEYWORD);
    }

    /**
     * Whether {@code final} - an identifier where it is a word of the language - follows among the siblings, before a
     * body or a base list.
     */
    private static boolean hasFinal(@Nullable ASTNode from) {
        for (ASTNode node = from; node != null; node = node.getTreeNext()) {
            IElementType type = node.getElementType();
            if (type == CPsiTokens.LBRACE || type == CPsiTokens.SEMICOLON || type == CPsiTokens.COLON || type == CPsiTokens.EQ) {
                return false;
            }
            if (type == CPsiTokens.IDENTIFIER && node.getText().equals("final") && node.getTreePrev() != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The access of a member of a class, a struct or a union; {@code null} for a declaration which is not a member.
     */
    public static @Nullable CMemberAccess accessOf(PsiElement declaration) {
        PsiElement parent = declaration.getParent();
        CMemberAccess section = null;
        while (parent instanceof CPsiAccessorOwner) {
            if (section == null) {
                section = sectionAccess(parent);
            }
            parent = parent.getParent();
        }
        if (parent == null || !isAggregate(parent) || parent instanceof CPsiEnum) {
            return null;
        }
        if (section != null) {
            return section;
        }
        return parent instanceof CPsiClass ? CMemberAccess.PRIVATE : CMemberAccess.PUBLIC;
    }

    private static @Nullable CMemberAccess sectionAccess(PsiElement section) {
        for (ASTNode child = section.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            IElementType type = child.getElementType();
            if (type == CPsiTokens.PUBLIC_KEYWORD) {
                return CMemberAccess.PUBLIC;
            }
            if (type == CPsiTokens.PROTECTED_KEYWORD) {
                return CMemberAccess.PROTECTED;
            }
            if (type == CPsiTokens.PRIVATE_KEYWORD) {
                return CMemberAccess.PRIVATE;
            }
            if (!CPsiTokens.WHITE_SPACE_SET.contains(type) && !(child.getPsi() instanceof PsiComment)) {
                return null;
            }
        }
        return null;
    }

    /**
     * The declarations a child of a scope - a block, a class body, a namespace, the file - introduces into it: itself,
     * the members of an access section, of an anonymous namespace, the constants of an unscoped enum and the aggregate a
     * typedef declares.
     */
    public static void collectIntroduced(PsiElement child, List<PsiElement> into) {
        CDeclarationStub stub = stubOf(child);
        if (stub != null) {
            collectIntroduced(stub, into);
            return;
        }
        if (child instanceof CPsiAccessorOwner) {
            for (PsiElement member = child.getFirstChild(); member != null; member = member.getNextSibling()) {
                collectIntroduced(member, into);
            }
            return;
        }
        if (usingOf(child) == Using.DECLARATION) {
            into.add(child);
            return;
        }
        CDeclarationKind kind = kindOf(child);
        if (kind == null) {
            return;
        }
        boolean named = nameIdentifier(child) != null;
        if (kind == CDeclarationKind.NAMESPACE && !named) {
            // namespace { ... }: its members are those of the enclosing scope
            for (PsiElement member = child.getFirstChild(); member != null; member = member.getNextSibling()) {
                collectIntroduced(member, into);
            }
            return;
        }
        if (named) {
            into.add(child);
        }
        if (child instanceof CPsiEnum enumElement && !isScopedEnum(enumElement)) {
            for (CPsiEnumConstant constant : enumElement.getConstants()) {
                into.add(constant);
            }
        }
        else if (child instanceof CPsiTypeDeclaration) {
            // typedef struct Point { ... } Point_t;
            for (PsiElement inner = child.getFirstChild(); inner != null; inner = inner.getNextSibling()) {
                if (isAggregate(inner)) {
                    collectIntroduced(inner, into);
                }
            }
        }
    }

    /**
     * The same, of the stubs: an access section has none - its members are the class's children there - an anonymous
     * namespace is one without a name, the aggregate of a typedef its child.
     */
    private static void collectIntroduced(CDeclarationStub stub, List<PsiElement> into) {
        PsiElement psi = stub.getPsi();
        if (stub.is(CDeclarationStub.USING_DECLARATION)) {
            into.add(psi);
            return;
        }
        if (stub.is(CDeclarationStub.USING_DIRECTIVE)) {
            return;
        }
        if (psi instanceof CPsiNamespaceDeclaration && stub.getName() == null) {
            for (StubElement<?> member : stub.getChildrenStubs()) {
                if (member instanceof CDeclarationStub declaration) {
                    collectIntroduced(declaration, into);
                }
            }
            return;
        }
        if (stub.getName() != null) {
            into.add(psi);
        }
        if (psi instanceof CPsiEnum && !stub.is(CDeclarationStub.SCOPED_ENUM)) {
            for (StubElement<?> constant : stub.getChildrenStubs()) {
                into.add(constant.getPsi());
            }
        }
        else if (psi instanceof CPsiTypeDeclaration) {
            for (StubElement<?> inner : stub.getChildrenStubs()) {
                if (inner instanceof CDeclarationStub declaration && isAggregate(declaration.getPsi())) {
                    collectIntroduced(declaration, into);
                }
            }
        }
    }

    /**
     * {@code enum class E} and {@code enum struct E}: the constants are reached through {@code E::}.
     */
    public static boolean isScopedEnum(CPsiEnum element) {
        CDeclarationStub stub = stubOf(element);
        if (stub != null) {
            return stub.is(CDeclarationStub.SCOPED_ENUM);
        }
        ASTNode node = element.getNode();
        return node.findChildByType(CPsiTokens.CLASS_KEYWORD) != null || node.findChildByType(CPsiTokens.STRUCT_KEYWORD) != null;
    }

    /**
     * The members a class, struct, union, enum or namespace block declares itself - not those of its bases, nor of other
     * blocks of the same namespace.
     */
    public static List<PsiElement> ownMembersOf(PsiElement owner) {
        List<PsiElement> members = new ArrayList<>();
        StubElement<?> ownerStub = owner instanceof PsiFileImpl file ? file.getStub() : stubOf(owner);
        if (ownerStub != null) {
            // the declarations of the stubs: the file - a header resolve looks into - is not parsed for them
            if (owner instanceof CPsiEnum) {
                for (StubElement<?> constant : ownerStub.getChildrenStubs()) {
                    members.add(constant.getPsi());
                }
                return members;
            }
            for (StubElement<?> child : ownerStub.getChildrenStubs()) {
                if (child instanceof CDeclarationStub declaration) {
                    collectIntroduced(declaration, members);
                }
            }
            return members;
        }
        if (owner instanceof CPsiEnum enumElement) {
            members.addAll(List.of(enumElement.getConstants()));
            return members;
        }
        for (PsiElement child = owner.getFirstChild(); child != null; child = child.getNextSibling()) {
            collectIntroduced(child, members);
        }
        return members;
    }

    public static List<PsiElement> topLevelDeclarationsOf(PsiFile file) {
        return ownMembersOf(file);
    }

    /**
     * What all the uses of a local or a parameter are in: its function, its lambda, the handler of its {@code catch}, the
     * prototype it names a parameter of; {@code null} for a declaration seen outside its body.
     */
    public static @Nullable PsiElement localOwner(PsiElement declaration) {
        if (declaration instanceof CPsiParameter) {
            PsiElement list = declaration.getParent();
            return list instanceof CPsiParameterList ? list.getParent() : null;
        }
        if (declaration instanceof CPsiLocalVariable) {
            PsiElement owner = null;
            for (PsiElement element = declaration.getParent(); element != null && !(element instanceof PsiFile); element = element.getParent()) {
                if (element instanceof CPsiImplementingMethod) {
                    return element;
                }
                if (element instanceof CPsiCodeBlock || element instanceof CPsiCallExpression) {
                    owner = element;
                }
            }
            return owner;
        }
        return null;
    }

    public static <T> @Nullable T childOfType(PsiElement element, Class<T> type) {
        for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
        }
        return null;
    }

    /**
     * The tokens of {@code node} as the parser saw them - those its macros expanded to, not the macros nor the
     * directives - separated by spaces: text a light tree of it is parsed of.
     */
    public static void appendExpandedTokens(ASTNode node, StringBuilder builder) {
        PsiElement psi = node.getPsi();
        if (psi instanceof OuterLanguageElement || node.getElementType() == CPreprocessorElementTypes.MACRO_INVOCATION
            || psi instanceof PsiComment) {
            return;
        }
        if (psi instanceof ForeignLeafPsiElement foreign) {
            builder.append(' ').append(foreign.getForeignType().getValue());
            return;
        }
        if (psi instanceof PsiWhiteSpace) {
            builder.append(' ');
            return;
        }
        ASTNode first = node.getFirstChildNode();
        if (first == null) {
            builder.append(' ').append(node.getChars());
            return;
        }
        for (ASTNode child = first; child != null; child = child.getTreeNext()) {
            appendExpandedTokens(child, builder);
        }
    }
}
