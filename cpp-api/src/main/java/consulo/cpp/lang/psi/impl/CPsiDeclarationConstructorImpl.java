/*
 * Copyright 2010-2013 napile.org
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

import org.jetbrains.annotations.NotNull;
import consulo.cpp.lang.psi.CPsiDeclarationConstructor;
import consulo.cpp.lang.psi.CPsiParameterList;
import consulo.language.ast.ASTNode;

/**
 * @author VISTALL
 * @date 15:28/07.01.13
 */
public class CPsiDeclarationConstructorImpl extends CPsiDeclarationStubElementImpl implements CPsiDeclarationConstructor {
	public CPsiDeclarationConstructorImpl(@NotNull ASTNode node) {
		super(node);
	}

	public CPsiDeclarationConstructorImpl(CDeclarationStub stub, IStubElementType nodeType) {
		super(stub, nodeType);
	}

	@Override
	public CPsiParameterList getParameterList() {
		return findChildByClass(CPsiParameterList.class);
	}
}
