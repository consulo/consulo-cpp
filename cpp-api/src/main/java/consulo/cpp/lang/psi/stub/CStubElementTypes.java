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

import consulo.cpp.lang.psi.CElementTypes;

/**
 * The stub element types of the C tree, for {@link CStubElementTypeHolder} to create before the indexes start.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public interface CStubElementTypes {
    CDeclarationStubElementType CLASS = (CDeclarationStubElementType) CElementTypes.CLASS;
    CDeclarationStubElementType STRUCT_DECLARATION = (CDeclarationStubElementType) CElementTypes.STRUCT_DECLARATION;
    CDeclarationStubElementType UNION_DECLARATION = (CDeclarationStubElementType) CElementTypes.UNION_DECLARATION;
    CDeclarationStubElementType ENUM = (CDeclarationStubElementType) CElementTypes.ENUM;
    CDeclarationStubElementType ENUM_CONSTANT = (CDeclarationStubElementType) CElementTypes.ENUM_CONSTANT;
    CDeclarationStubElementType NAMESPACE_DECLARATION = (CDeclarationStubElementType) CElementTypes.NAMESPACE_DECLARATION;
    CDeclarationStubElementType TYPE_DECLARATION = (CDeclarationStubElementType) CElementTypes.TYPE_DECLARATION;
    CDeclarationStubElementType DECLARATION = (CDeclarationStubElementType) CElementTypes.DECLARATION;
    CDeclarationStubElementType IMPLEMENTING_METHOD = (CDeclarationStubElementType) CElementTypes.IMPLEMENTING_METHOD;
    CDeclarationStubElementType DECLARATION_METHOD = (CDeclarationStubElementType) CElementTypes.DECLARATION_METHOD;
    CDeclarationStubElementType DECLARATION_CONSTRUCTOR = (CDeclarationStubElementType) CElementTypes.DECLARATION_CONSTRUCTOR;
    CDeclarationStubElementType FIELD = (CDeclarationStubElementType) CElementTypes.FIELD;
    CDeclarationStubElementType DECLARATION_FIELD = (CDeclarationStubElementType) CElementTypes.DECLARATION_FIELD;
}
