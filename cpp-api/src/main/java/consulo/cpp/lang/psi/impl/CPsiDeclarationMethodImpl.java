/*
 * Copyright 2011 napile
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

import consulo.cpp.lang.psi.stub.CDeclarationStub;
import consulo.language.psi.stub.IStubElementType;

import consulo.cpp.lang.psi.CPsiDeclarationMethod;
import consulo.cpp.lang.psi.CPsiParameterList;
import consulo.language.ast.ASTNode;

/**
 * @author VISTALL
 * @date 22:57/10.12.2011
 */
public class CPsiDeclarationMethodImpl extends CPsiDeclarationStubElementImpl implements CPsiDeclarationMethod {
	public CPsiDeclarationMethodImpl(@org.jetbrains.annotations.NotNull ASTNode node) {
		super(node);
	}

	public CPsiDeclarationMethodImpl(CDeclarationStub stub, IStubElementType nodeType) {
		super(stub, nodeType);
	}

	@Override
	public CPsiParameterList getParameterList() {
		return findChildByClass(CPsiParameterList.class);
	}
}
