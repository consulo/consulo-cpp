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
package consulo.cpp.util;

import consulo.annotation.access.RequiredReadAction;
import consulo.cpp.lang.psi.CPsiClass;
import consulo.cpp.lang.psi.CPsiDoubleColonTypeRef;
import consulo.cpp.lang.psi.CPsiFile;
import consulo.cpp.lang.psi.CPsiImplementingMethod;
import consulo.cpp.lang.psi.CPsiNamespaceDeclaration;
import consulo.cpp.lang.psi.CPsiStructDeclaration;
import consulo.cpp.lang.psi.CPsiUnionDeclaration;
import consulo.language.psi.PsiElement;
import consulo.language.psi.util.PsiTreeUtil;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * The functions a program starts in: {@code main} - and the {@code wmain}, {@code WinMain} and {@code wWinMain} of
 * Windows - defined in the global namespace, as a run gutter marks them.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public final class CEntryPoints {
    private static final Set<String> NAMES = Set.of("main", "wmain", "WinMain", "wWinMain");

    private CEntryPoints() {
    }

    /**
     * Whether the element is the definition of an entry point.
     */
    @RequiredReadAction
    public static boolean isEntryPoint(@Nullable PsiElement element) {
        if (!(element instanceof CPsiImplementingMethod method) || !NAMES.contains(method.getName())) {
            return false;
        }
        // a member - A::main - or a function of a namespace or a class is not the program's
        if (PsiTreeUtil.getChildOfType(method, CPsiDoubleColonTypeRef.class) != null) {
            return false;
        }
        return PsiTreeUtil.getParentOfType(method, CPsiNamespaceDeclaration.class, CPsiClass.class, CPsiStructDeclaration.class,
            CPsiUnionDeclaration.class) == null;
    }

    /**
     * The entry point the file defines; null when it defines none.
     */
    @RequiredReadAction
    public static @Nullable CPsiImplementingMethod findEntryPoint(CPsiFile file) {
        for (CPsiImplementingMethod method : PsiTreeUtil.findChildrenOfType(file, CPsiImplementingMethod.class)) {
            if (isEntryPoint(method)) {
                return method;
            }
        }
        return null;
    }
}
