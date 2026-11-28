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

package consulo.cpp.impl.projectView;

import consulo.annotation.component.ExtensionImpl;
import consulo.application.dumb.DumbAware;
import consulo.cpp.impl.projectView.node.CFileTreeNode;
import consulo.language.psi.PsiElement;
import consulo.project.ui.view.tree.AbstractTreeNode;
import consulo.project.ui.view.tree.SelectableTreeStructureProvider;
import consulo.project.ui.view.tree.ViewSettings;
import org.jetbrains.annotations.Nullable;
import consulo.cpp.lang.psi.CPsiFile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * @author VISTALL
 * @date 17:19/07.01.13
 */
@ExtensionImpl
public class CProjectViewProvider implements SelectableTreeStructureProvider, DumbAware {
    /**
     * The file itself: a node is chosen without its tree, which for a file of a large project - an Unreal one includes
     * thousands of headers - takes as long as parsing it.
     */
    @Nullable
    @Override
    public PsiElement getTopLevelElement(PsiElement element) {
        return element instanceof CPsiFile ? element : null;
    }

    @Override
    public Collection<AbstractTreeNode> modify(AbstractTreeNode parent, Collection<AbstractTreeNode> children, ViewSettings settings) {
        List<AbstractTreeNode> result = new ArrayList<>(children.size());

        for (AbstractTreeNode<?> child : children) {
            Object childValue = child.getValue();

            // a file node, its declarations listed when it is expanded: showing a folder parses none of its files
            if (childValue instanceof CPsiFile file) {
                result.add(new CFileTreeNode(file.getProject(), file, settings));
            }
            else {
                result.add(child);
            }
        }

        return result;
    }
}
