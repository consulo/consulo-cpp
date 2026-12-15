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

import consulo.annotation.access.RequiredReadAction;
import consulo.cpp.lang.CLanguage;
import consulo.cpp.lang.psi.stub.CDeclarationStub;
import consulo.cpp.lang.version.CLanguageVersions;
import consulo.language.psi.FileContextUtil;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiFileFactory;
import consulo.language.psi.SmartPointerManager;
import consulo.util.dataholder.Key;
import org.jspecify.annotations.Nullable;

/**
 * A variable or a function of the stubs as a small tree of its own: its declaration text - its type, its declarator,
 * its parameters, macros expanded - parsed alone, in the place of the declaration. What its type is, what it takes,
 * is told by it rather than by the tree of its file - a header of the engine, which would be parsed with all it includes.
 *
 * @author VISTALL
 * @since 2026-12-15
 */
public final class CLightDeclarations {
    private record Light(String text, PsiElement declaration) {
    }

    private static final Key<Light> LIGHT = Key.create("CLightDeclarations.light");

    private static final Key<Light> TEMPLATE_ANCHOR = Key.create("CLightDeclarations.templateAnchor");

    private CLightDeclarations() {
    }

    /**
     * The light copy of {@code declaration} while its file is not parsed; null for a declaration of a parsed file, or
     * one whose stub keeps no text.
     */
    @RequiredReadAction
    public static @Nullable PsiElement of(PsiElement declaration) {
        CDeclarationStub stub = CDeclarations.stubOf(declaration);
        String text = stub == null ? null : stub.getDeclarationText();
        if (text == null) {
            return null;
        }
        Light known = declaration.getUserData(LIGHT);
        if (known != null && known.text().equals(text) && known.declaration().isValid()) {
            return known.declaration();
        }
        // its names are looked up as from within the declaration: its own template parameters, then its class, its
        // namespace, its file and what that includes
        PsiElement parsed = parse(declaration, declaration, text);
        if (parsed != null) {
            declaration.putUserData(LIGHT, new Light(text, parsed));
        }
        return parsed;
    }

    /**
     * A light declaration right after the template heads of {@code declaration}, the parameters of whose heads are the
     * declaration's: kept, so a parameter is the same element wherever it is asked for.
     */
    @RequiredReadAction
    public static @Nullable PsiElement templateAnchorOf(PsiElement declaration) {
        CDeclarationStub stub = CDeclarations.stubOf(declaration);
        String heads = stub == null ? null : stub.getTemplateHeads();
        if (heads == null) {
            return null;
        }
        String text = heads + " int __consulo_template_anchor";
        Light known = declaration.getUserData(TEMPLATE_ANCHOR);
        if (known != null && known.text().equals(text) && known.declaration().isValid()) {
            return known.declaration();
        }
        PsiElement parsed = parse(declaration, declaration.getParent(), text);
        if (parsed != null) {
            declaration.putUserData(TEMPLATE_ANCHOR, new Light(text, parsed));
        }
        return parsed;
    }

    @RequiredReadAction
    private static @Nullable PsiElement parse(PsiElement declaration, @Nullable PsiElement place, String text) {
        if (place == null) {
            return null;
        }
        PsiFile file = PsiFileFactory.getInstance(declaration.getProject())
            .createFileFromText("_.cpp", CLanguage.INSTANCE, CLanguageVersions.of(declaration), text + ";");
        file.putUserData(FileContextUtil.INJECTED_IN_ELEMENT, SmartPointerManager.getInstance(declaration.getProject()).createSmartPsiElementPointer(place));
        for (PsiElement child : CDeclarations.ownMembersOf(file)) {
            CDeclarationKind kind = CDeclarations.kindOf(child);
            if (kind == CDeclarationKind.VARIABLE || kind == CDeclarationKind.FUNCTION) {
                return child;
            }
        }
        return null;
    }
}
