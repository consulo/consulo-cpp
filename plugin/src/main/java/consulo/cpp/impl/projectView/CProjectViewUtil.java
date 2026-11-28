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

import consulo.cpp.impl.projectView.node.CClassTreeNode;
import consulo.cpp.impl.projectView.node.CMethodTreeNode;
import consulo.project.Project;
import consulo.project.ui.view.tree.AbstractTreeNode;
import consulo.project.ui.view.tree.ViewSettings;
import consulo.cpp.lang.psi.CPsiClass;
import consulo.cpp.lang.psi.CPsiDeclaration;
import consulo.cpp.lang.psi.CPsiDeclarationMethod;

import java.util.List;

/**
 * @author VISTALL
 * @date 17:23/07.01.13
 */
public class CProjectViewUtil {
    public static void addChildren(Project p, ViewSettings viewSettings, List<AbstractTreeNode> list, CPsiDeclaration[] declarations) {
        for (CPsiDeclaration declaration : declarations) {
            if (declaration instanceof CPsiClass) {
                list.add(new CClassTreeNode(p, (CPsiClass) declaration, viewSettings));
            }
            else if (declaration instanceof CPsiDeclarationMethod) {
                list.add(new CMethodTreeNode(p, (CPsiDeclarationMethod) declaration, viewSettings));
            }
        }
    }
}
