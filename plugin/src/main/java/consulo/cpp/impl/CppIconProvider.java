package consulo.cpp.impl;

import consulo.annotation.access.RequiredReadAction;
import consulo.annotation.component.ExtensionImpl;
import consulo.application.AllIcons;
import consulo.language.icon.IconDescriptor;
import consulo.language.icon.IconDescriptorUpdater;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.stub.IStubElementType;
import consulo.language.psi.stub.StubElement;
import consulo.cpp.lang.psi.CElementTypes;
import consulo.cpp.lang.psi.impl.CPsiNamedStubElementImpl;
import consulo.cpp.lang.psi.stub.CDeclarationStub;
import consulo.cpp.lang.psi.stub.CDeclarationStubElementType;
import consulo.ui.image.Image;
import org.jspecify.annotations.Nullable;
import consulo.cpp.lang.CLanguage;
import consulo.cpp.lang.psi.CPsiEnum;
import consulo.cpp.lang.psi.CPsiEnumConstant;
import consulo.cpp.lang.psi.CPsiParameter;
import consulo.cpp.lang.psi.resolve.CDeclarationKind;
import consulo.cpp.lang.psi.resolve.CDeclarations;
import consulo.cpp.lang.psi.resolve.CMemberAccess;

import jakarta.annotation.Nonnull;

@ExtensionImpl
public class CppIconProvider implements IconDescriptorUpdater
{
	@RequiredReadAction
	@Override
	public void updateIcon(@Nonnull IconDescriptor iconDescriptor, @Nonnull PsiElement element, int flags)
	{
		// a file has the icon of its type; asking its tree would switch it off its stubs
		if(element instanceof PsiFile || element.getLanguage() != CLanguage.INSTANCE)
		{
			return;
		}
		if(element instanceof CPsiNamedStubElementImpl named && named.getGreenStub() != null)
		{
			// of the stub, not to parse the file for the icon of a Go to Class item or a project view node
			CDeclarationStub stub = named.getGreenStub();
			Image icon = iconOfStub(named, stub);
			if(icon != null)
			{
				iconDescriptor.setMainIcon(icon);
			}
			setAccessIcon(iconDescriptor, stub.getAccess());
			setMarks(iconDescriptor, stub.isStatic(), stub.isConstant());
			return;
		}
		if(element.getNode() == null)
		{
			return;
		}
		CDeclarationKind kind = CDeclarations.kindOf(element);
		if(kind == null)
		{
			return;
		}
		switch(kind)
		{
			case FUNCTION:
				iconDescriptor.setMainIcon(CDeclarations.isMemberFunction(element) ? AllIcons.Nodes.Method : AllIcons.Nodes.Function);
				break;
			case TYPE:
				if(element.getFirstChild() == null || CDeclarations.isTypeAlias(element))
				{
					iconDescriptor.setMainIcon(AllIcons.Nodes.TypeAlias);
				}
				else
				{
					iconDescriptor.setMainIcon(element instanceof CPsiEnum ? AllIcons.Nodes.Enum : AllIcons.Nodes.Class);
				}
				break;
			case NAMESPACE:
				iconDescriptor.setMainIcon(AllIcons.Nodes.Package);
				break;
			case VARIABLE:
				if(element instanceof CPsiParameter)
				{
					iconDescriptor.setMainIcon(AllIcons.Nodes.Parameter);
				}
				else if(element instanceof CPsiEnumConstant || CDeclarations.enclosingAggregate(element) != null)
				{
					iconDescriptor.setMainIcon(AllIcons.Nodes.Field);
				}
				else
				{
					iconDescriptor.setMainIcon(AllIcons.Nodes.Variable);
				}
				break;
		}
		setAccessIcon(iconDescriptor, CDeclarations.accessOf(element));
		setMarks(iconDescriptor, CDeclarations.isStatic(element), CDeclarations.isConstant(element));
	}

	/**
	 * The static mark, and the final mark of what cannot change: a const variable, a const member function, a final
	 * class or function.
	 */
	private static void setMarks(IconDescriptor iconDescriptor, boolean isStatic, boolean constant)
	{
		if(isStatic)
		{
			iconDescriptor.addLayerIcon(AllIcons.Nodes.StaticMark);
		}
		if(constant)
		{
			iconDescriptor.addLayerIcon(AllIcons.Nodes.FinalMark);
		}
	}

	/**
	 * The public, protected or private mark of a member, on the right.
	 */
	private static void setAccessIcon(IconDescriptor iconDescriptor, @Nullable CMemberAccess access)
	{
		if(access == null)
		{
			return;
		}
		iconDescriptor.setRightIcon(switch(access)
		{
			case PUBLIC -> AllIcons.Nodes.C_public;
			case PROTECTED -> AllIcons.Nodes.C_protected;
			case PRIVATE -> AllIcons.Nodes.C_private;
		});
	}

	private static @Nullable Image iconOfStub(CPsiNamedStubElementImpl element, CDeclarationStub stub)
	{
		IStubElementType<?, ?> type = stub.getStubType();
		if(type == CElementTypes.NAMESPACE_DECLARATION)
		{
			return AllIcons.Nodes.Package;
		}
		if(type == CElementTypes.ENUM)
		{
			return AllIcons.Nodes.Enum;
		}
		if(type == CElementTypes.CLASS || type == CElementTypes.STRUCT_DECLARATION || type == CElementTypes.UNION_DECLARATION)
		{
			return AllIcons.Nodes.Class;
		}
		if(stub.isType())
		{
			return AllIcons.Nodes.TypeAlias;
		}
		boolean member = stub.getQualifier() != null || inType(stub);
		if(type == CElementTypes.IMPLEMENTING_METHOD || type == CElementTypes.DECLARATION_METHOD || type == CElementTypes.DECLARATION_CONSTRUCTOR)
		{
			return member ? AllIcons.Nodes.Method : AllIcons.Nodes.Function;
		}
		if(type == CElementTypes.ENUM_CONSTANT)
		{
			return AllIcons.Nodes.Field;
		}
		if(type == CElementTypes.FIELD || type == CElementTypes.DECLARATION_FIELD)
		{
			return member ? AllIcons.Nodes.Field : AllIcons.Nodes.Variable;
		}
		return null;
	}

	/**
	 * Whether the declaration is in a class, a struct or a union.
	 */
	private static boolean inType(CDeclarationStub stub)
	{
		StubElement<?> parent = stub.getParentStub();
		while(parent instanceof CDeclarationStub declaration && !(declaration.getStubType() instanceof CDeclarationStubElementType container && container.isContainer()))
		{
			parent = parent.getParentStub();
		}
		return parent instanceof CDeclarationStub declaration && declaration.getStubType() != CElementTypes.NAMESPACE_DECLARATION;
	}
}
