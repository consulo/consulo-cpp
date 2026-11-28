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

import consulo.language.ast.ASTNode;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiElementVisitor;
import consulo.language.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;
import consulo.cpp.lang.psi.CPsiEnumConstant;
import consulo.cpp.lang.psi.CPsiExpression;
import consulo.cpp.lang.psi.CPsiTokens;
import consulo.cpp.lang.psi.visitor.CPsiElementVisitor;

/**
 * @author VISTALL
 * @date 17:51/14.12.2011
 */
public class CPsiEnumConstantImpl extends CPsiNamedStubElementImpl implements CPsiEnumConstant
{
	public CPsiEnumConstantImpl(@org.jetbrains.annotations.NotNull ASTNode node)
	{
		super(node);
	}

	public CPsiEnumConstantImpl(CDeclarationStub stub, IStubElementType nodeType) {
		super(stub, nodeType);
	}

	@Override
	public void accept(@NotNull PsiElementVisitor visitor)
	{
		if(visitor instanceof CPsiElementVisitor)
		{
			((CPsiElementVisitor) visitor).visitEnumConstant(this);
		}
		else
		{
			super.accept(visitor);
		}
	}

	@Override
	public CPsiExpression getExpression()
	{
		return findChildByClass(CPsiExpression.class);
	}
}
