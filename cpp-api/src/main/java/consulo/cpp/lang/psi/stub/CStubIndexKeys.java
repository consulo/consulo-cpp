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
import consulo.language.psi.stub.StubIndexKey;

/**
 * @author VISTALL
 * @since 2026-11-28
 */
public interface CStubIndexKeys {
    /**
     * The types - classes, structs, unions, enums, typedefs - by their short name.
     */
    StubIndexKey<String, CPsiNameElementOwner> TYPE_BY_NAME = StubIndexKey.createIndexKey("cpp.type.by.name");

    /**
     * Every declaration outside function bodies by its short name.
     */
    StubIndexKey<String, CPsiNameElementOwner> SYMBOL_BY_NAME = StubIndexKey.createIndexKey("cpp.symbol.by.name");
}
