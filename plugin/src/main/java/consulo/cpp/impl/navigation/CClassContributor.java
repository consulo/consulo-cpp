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
import consulo.annotation.component.ExtensionImpl;
import consulo.application.util.function.Processor;
import consulo.content.scope.SearchScope;
import consulo.cpp.lang.psi.stub.CStubIndexKeys;
import consulo.ide.navigation.GotoClassOrTypeContributor;
import consulo.language.psi.search.FindSymbolParameters;
import consulo.language.psi.stub.IdFilter;
import consulo.navigation.NavigationItem;
import org.jspecify.annotations.Nullable;

/**
 * Go to Class: the classes, structs, unions, enums and typedefs.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
@ExtensionImpl
public class CClassContributor implements GotoClassOrTypeContributor {
    @Override
    public void processNames(Processor<String> processor, SearchScope scope, @Nullable IdFilter filter) {
        CNavigation.processNames(CStubIndexKeys.TYPE_BY_NAME, processor, scope, filter);
    }

    @Override
    public void processElementsWithName(String name, Processor<NavigationItem> processor, FindSymbolParameters parameters) {
        CNavigation.processElements(CStubIndexKeys.TYPE_BY_NAME, name, processor, parameters);
    }

    @RequiredReadAction
    @Override
    public @Nullable String getQualifiedName(NavigationItem item) {
        return CNavigation.qualifiedName(item);
    }

    @Override
    public @Nullable String getQualifiedNameSeparator() {
        return "::";
    }
}
