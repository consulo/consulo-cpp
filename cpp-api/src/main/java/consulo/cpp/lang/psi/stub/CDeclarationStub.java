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

import consulo.cpp.lang.psi.CPsiNameElementOwner;
import consulo.cpp.lang.psi.resolve.CMemberAccess;
import consulo.language.psi.stub.IStubElementType;
import consulo.language.psi.stub.StubBase;
import consulo.language.psi.stub.StubElement;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A declaration of the C tree outside function bodies - a namespace, a class, an enum, a typedef, a function, a
 * variable - as the index keeps it: its name, and the qualifier it is written with, {@code Outer::Inner} of
 * {@code void Outer::Inner::run() { }}.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public class CDeclarationStub extends StubBase<CPsiNameElementOwner> {
    /**
     * It declares a type: a class, a struct, a union, an enum, a typedef, a {@code using} alias.
     */
    public static final int TYPE = 1;
    /**
     * It is found by its name: not a forward declaration - {@code class AActor;} - nor a {@code using} bringing in a
     * name declared elsewhere.
     */
    public static final int INDEXED = 2;
    /**
     * The two bits of the access of a member: {@link CMemberAccess} ordinal + 1, 0 for a declaration not a member.
     */
    private static final int ACCESS_SHIFT = 2;
    private static final int ACCESS_MASK = 3 << ACCESS_SHIFT;
    /**
     * It is declared {@code static}.
     */
    public static final int STATIC = 16;
    /**
     * It cannot change: a {@code const} variable, a {@code const} member function, a {@code final} class or function.
     */
    public static final int CONSTANT = 32;
    /**
     * {@code using namespace ns;}
     */
    public static final int USING_DIRECTIVE = 64;
    /**
     * {@code using ns::name;}
     */
    public static final int USING_DECLARATION = 128;
    /**
     * {@code using Alias = Type;}
     */
    public static final int USING_ALIAS = 256;
    /**
     * {@code template <...> concept C = ...;}
     */
    public static final int CONCEPT = 512;
    /**
     * {@code enum class E}: its constants are reached through {@code E::}.
     */
    public static final int SCOPED_ENUM = 1024;
    /**
     * {@code inline namespace}: its members are members of the namespace around it too.
     */
    public static final int INLINE_NAMESPACE = 2048;
    /**
     * A class, struct, union or enum with its body, not only declared.
     */
    public static final int HAS_BODY = 4096;
    /**
     * A template head - {@code template <class T>} - is before it.
     */
    public static final int TEMPLATE = 8192;

    private final @Nullable String myName;
    private final @Nullable String myQualifier;
    private final int myFlags;
    /**
     * Where its name is in the file - where navigation opens it; -1 when unknown.
     */
    private final int myNameOffset;
    /**
     * What a {@code using}, a namespace alias or a type alias names, as written - {@code ns::inner} of
     * {@code using namespace ns::inner;}, {@code FUnixPlatformTypes} of {@code typedef FUnixPlatformTypes FPlatformTypes;};
     * null for any other declaration.
     */
    private final @Nullable String myTarget;
    /**
     * The names of the bases of a class, as written without their template arguments - {@code TBase} of
     * {@code : public TBase<T>}; empty for any other declaration.
     */
    private final List<String> myBases;
    /**
     * A variable or a function as it is declared, its macros expanded, without its body nor its initializer -
     * {@code UWorld* GetWorld() const}: what its type is told by; null for any other declaration.
     */
    private final @Nullable String myDeclarationText;
    /**
     * The template heads before the declaration as written, macros expanded - {@code template <typename T>}; null for a
     * declaration of no template.
     */
    private final @Nullable String myTemplateHeads;

    public CDeclarationStub(@Nullable StubElement parent,
                            IStubElementType elementType,
                            @Nullable String name,
                            @Nullable String qualifier,
                            int flags,
                            int nameOffset,
                            @Nullable String target,
                            List<String> bases,
                            @Nullable String declarationText,
                            @Nullable String templateHeads) {
        super(parent, elementType);
        myName = name;
        myQualifier = qualifier;
        myFlags = flags;
        myNameOffset = nameOffset;
        myTarget = target;
        myBases = List.copyOf(bases);
        myDeclarationText = declarationText;
        myTemplateHeads = templateHeads;
    }

    public @Nullable String getTemplateHeads() {
        return myTemplateHeads;
    }

    public @Nullable String getDeclarationText() {
        return myDeclarationText;
    }

    public List<String> getBases() {
        return myBases;
    }

    public @Nullable String getTarget() {
        return myTarget;
    }

    public int getNameOffset() {
        return myNameOffset;
    }

    public int getFlags() {
        return myFlags;
    }

    public boolean isType() {
        return (myFlags & TYPE) != 0;
    }

    public boolean isIndexed() {
        return (myFlags & INDEXED) != 0;
    }

    public boolean isStatic() {
        return (myFlags & STATIC) != 0;
    }

    public boolean is(int flag) {
        return (myFlags & flag) != 0;
    }

    public boolean isConstant() {
        return (myFlags & CONSTANT) != 0;
    }

    /**
     * The access of a member of a class, a struct or a union; null for a declaration not a member.
     */
    public @Nullable CMemberAccess getAccess() {
        int access = (myFlags & ACCESS_MASK) >> ACCESS_SHIFT;
        return access == 0 ? null : CMemberAccess.values()[access - 1];
    }

    public static int accessFlags(@Nullable CMemberAccess access) {
        return access == null ? 0 : (access.ordinal() + 1) << ACCESS_SHIFT;
    }

    public @Nullable String getName() {
        return myName;
    }

    public @Nullable String getQualifier() {
        return myQualifier;
    }

    /**
     * Where the declaration is: the names of the namespaces and classes around it, then its qualifier, joined by
     * {@code ::}; empty at file level.
     */
    public String getContainerName() {
        StringBuilder builder = new StringBuilder();
        for (StubElement<?> parent = getParentStub(); parent != null; parent = parent.getParentStub()) {
            if (parent instanceof CDeclarationStub declaration && declaration.getStubType() instanceof CDeclarationStubElementType type
                && type.isContainer() && declaration.getName() != null) {
                builder.insert(0, builder.length() == 0 ? declaration.getName() : declaration.getName() + "::");
            }
        }
        if (myQualifier != null && !myQualifier.isEmpty()) {
            if (builder.length() > 0) {
                builder.append("::");
            }
            builder.append(myQualifier);
        }
        return builder.toString();
    }
}
