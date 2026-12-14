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

package consulo.cpp.impl.projectView.node;

import consulo.language.psi.PsiNavigationSupport;
import consulo.util.concurrent.coroutine.Coroutine;
import consulo.navigation.NavigationResult;
import consulo.navigation.NavigationRequest;
import consulo.navigation.NavigateOptions;
import consulo.navigation.Navigatable;
import consulo.language.icon.IconDescriptorUpdaters;
import consulo.language.psi.PsiElement;
import consulo.project.Project;
import consulo.project.ui.view.tree.AbstractTreeNode;
import consulo.project.ui.view.tree.ProjectViewNode;
import consulo.project.ui.view.tree.ViewSettings;
import consulo.ui.ex.tree.PresentationData;
import consulo.virtualFileSystem.VirtualFile;
import org.jetbrains.annotations.NotNull;
import consulo.cpp.lang.psi.CPsiDeclaration;

import java.util.Collection;
import java.util.Collections;

/**
 * @author VISTALL
 * @date 19:06/07.01.13
 */
public abstract class CBaseTreeNode<D extends CPsiDeclaration> extends ProjectViewNode<D>
{
	public CBaseTreeNode(Project project, D d, ViewSettings viewSettings)
	{
		super(project, d, viewSettings);
	}

	@NotNull
	@Override
	public Collection<? extends AbstractTreeNode<?>> getChildren()
	{
		return Collections.emptyList();
	}

	@Override
	public NavigateOptions calcNavigateOptions()
	{
		return NavigateOptions.SOURCE;
	}

	@Override
	public boolean contains(@NotNull VirtualFile file)
	{
		return false;
	}

	@Override
	public Coroutine<NavigationRequest, NavigationResult> navigateAsync()
	{
		return Navigatable.navigationTo(request ->
		{
			CPsiDeclaration declaration = getValue();

			PsiElement nameIdentifier = declaration == null ? null : declaration.getNameIdentifier();
			return nameIdentifier == null ? null : PsiNavigationSupport.getInstance().getDescriptor(nameIdentifier);
		});
	}

	@Override
	protected void update(PresentationData presentation)
	{
		presentation.setPresentableText(getValue().getName());

		presentation.setIcon(IconDescriptorUpdaters.getIcon(getValue(), 0));
	}
}
