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
import consulo.content.scope.SearchScope;
import consulo.cpp.lang.psi.CPsiDeclarationMethod;
import consulo.cpp.lang.psi.resolve.CDeclarationKind;
import consulo.cpp.lang.psi.resolve.CDeclarations;
import consulo.cpp.lang.psi.resolve.CMacroArguments;
import consulo.cpp.lang.psi.resolve.CNameChainReference;
import consulo.cpp.lang.psi.resolve.CNameResolver;
import consulo.cpp.lang.psi.resolve.CRawNameReferences;
import consulo.cpp.lang.psi.resolve.CTemplateArgumentReferences;
import consulo.cpp.lang.psi.resolve.CTemplateHeadReferences;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiReference;
import consulo.language.psi.scope.LocalSearchScope;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What the named declarations of the C tree share, whether built on the tree alone or on a stub too: their offset, the
 * scope of their usages and their references.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public final class CDeclarationPsi {
    private CDeclarationPsi() {
    }

    /**
     * The offset of the name; of a name a macro made from its argument - DECLARE(int, counter) - where the argument is
     * written; else {@code fallback}.
     */
    @RequiredReadAction
    public static int textOffset(PsiElement declaration, @Nullable PsiElement identifier, int fallback) {
        if (identifier != null && identifier.getTextLength() > 0) {
            return identifier.getTextOffset();
        }
        int written = identifier == null ? -1 : CMacroArguments.offsetWritten(identifier);
        return written >= 0 ? written : fallback;
    }

    /**
     * The usages of a local or a parameter are all in its function.
     */
    @RequiredReadAction
    public static SearchScope useScope(PsiElement declaration, SearchScope fallback) {
        PsiElement owner = CDeclarations.localOwner(declaration);
        return owner != null ? new LocalSearchScope(owner) : fallback;
    }

    /**
     * {@code using namespace ns;} and {@code using ns::name;} name what they bring in.
     */
    @RequiredReadAction
    public static @Nullable PsiReference reference(PsiElement declaration) {
        CDeclarations.Using using = CDeclarations.usingOf(declaration);
        if (using == CDeclarations.Using.DIRECTIVE) {
            return CNameChainReference.of(declaration, CDeclarationKind.NAMESPACES, CNameResolver.NO_DIRECTIVES);
        }
        if (using == CDeclarations.Using.DECLARATION) {
            return CNameChainReference.of(declaration, CDeclarationKind.ALL);
        }
        return null;
    }

    /**
     * Its own reference, those of the qualifiers of a using-declaration, of the names of a constructor's initializers
     * and, of a class, of the defaults of its member templates.
     */
    @RequiredReadAction
    public static PsiReference[] references(PsiElement declaration, @Nullable PsiReference own) {
        List<PsiReference> references = new ArrayList<>();
        if (own != null) {
            references.add(own);
        }
        if (CDeclarations.usingOf(declaration) != null) {
            CTemplateArgumentReferences.addArguments(declaration, references);
        }
        if (declaration instanceof CPsiDeclarationMethod) {
            CRawNameReferences.addMemberInitializers(declaration, references);
        }
        if (CDeclarations.isAggregate(declaration)) {
            // the defaults of the heads of its member templates
            CTemplateHeadReferences.addDefaults(declaration, references);
        }
        return references.toArray(PsiReference.EMPTY_ARRAY);
    }
}
