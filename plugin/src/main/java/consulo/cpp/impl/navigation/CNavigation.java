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
package consulo.cpp.impl.navigation;

import consulo.annotation.access.RequiredReadAction;
import consulo.content.scope.SearchScope;
import consulo.cpp.lang.psi.CPsiNameElementOwner;
import consulo.cpp.lang.psi.impl.CPsiNamedStubElementImpl;
import consulo.language.psi.search.FindSymbolParameters;
import consulo.language.psi.stub.IdFilter;
import consulo.language.psi.stub.StubIndex;
import consulo.language.psi.stub.StubIndexKey;
import consulo.navigation.NavigationItem;
import consulo.project.content.scope.ProjectAwareSearchScope;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Go to Class and Go to Symbol over the stub indexes of the C and C++ declarations.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
final class CNavigation {
    private CNavigation() {
    }

    static void processNames(
        StubIndexKey<String, CPsiNameElementOwner> key,
        Predicate<String> processor,
        SearchScope scope,
        @Nullable IdFilter filter
    ) {
        StubIndex.getInstance().processAllKeys(key, processor, (ProjectAwareSearchScope) scope, filter);
    }

    static void processElements(
        StubIndexKey<String, CPsiNameElementOwner> key,
        String name,
        Predicate<NavigationItem> processor,
        FindSymbolParameters parameters
    ) {
        StubIndex.getInstance().processElements(key, name, parameters.getProject(), parameters.getSearchScope(), parameters.getIdFilter(),
            CPsiNameElementOwner.class, element -> !(element instanceof NavigationItem item) || processor.test(item)
        );
    }

    /**
     * {@code ns::Outer::Inner}: the namespaces and classes around the declaration, and its name.
     */
    @RequiredReadAction
    static @Nullable String qualifiedName(NavigationItem item) {
        if (!(item instanceof CPsiNamedStubElementImpl element) || element.getName() == null) {
            return null;
        }
        String container = element.containerName();
        return container.isEmpty() ? element.getName() : container + "::" + element.getName();
    }
}
