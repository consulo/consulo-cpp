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
package consulo.cpp.it;

import consulo.application.Application;
import consulo.application.ReadAction;
import consulo.application.WriteAction;
import consulo.language.psi.scope.GlobalSearchScope;
import consulo.cpp.lang.CLanguage;
import consulo.cpp.lang.psi.CPsiDeclaration;
import consulo.cpp.lang.psi.CPsiFile;
import consulo.cpp.lang.psi.CPsiNameElementOwner;
import consulo.cpp.lang.psi.impl.CPsiNamedStubElementImpl;
import consulo.cpp.lang.psi.resolve.CDeclarations;
import consulo.cpp.lang.psi.resolve.CMemberAccess;
import consulo.cpp.lang.psi.stub.CDeclarationStub;
import consulo.cpp.lang.psi.stub.CStubIndexKeys;
import consulo.cpp.module.extension.CDefaultMutableModuleExtension;
import consulo.it.AllowLogError;
import consulo.it.HeadlessApplicationExtension;
import consulo.language.icon.IconDescriptorUpdaters;
import consulo.language.impl.psi.PsiFileImpl;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiReference;
import consulo.language.psi.PsiErrorElement;
import consulo.language.psi.util.PsiTreeUtil;
import consulo.language.impl.DebugUtil;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiManager;
import consulo.language.psi.stub.StubIndex;
import consulo.module.ModifiableModuleModel;
import consulo.module.Module;
import consulo.module.ModuleManager;
import consulo.module.content.ModuleRootManager;
import consulo.module.content.layer.ModifiableRootModel;
import consulo.project.DumbService;
import consulo.project.Project;
import consulo.project.ProjectManager;
import consulo.project.ProjectOpenContext;
import consulo.virtualFileSystem.LocalFileSystem;
import consulo.virtualFileSystem.VirtualFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The declarations outside function bodies are kept in the stubs and indexed by name: found without parsing their
 * file, with the macros of the module applied, and bound to the tree once it is parsed.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
@ExtendWith(HeadlessApplicationExtension.class)
@AllowLogError({
    "consulo.virtualFileSystem.internal.BaseVirtualFileManager",
    "consulo.application.impl.internal.BaseApplication",
    "consulo.ui.ex.impl.internal.action.ActionManagerImpl"
})
public class CStubIndexTest {
    private static final long TIMEOUT_SECONDS = 60;

    private static final String SOURCE = """
        #define DECLARE_STRUCT(Name) struct Name { int value; };
        namespace geo { class Point; }
        namespace geo {
        class Point {
            int hidden;
        protected:
            int guarded;
        public:
            int x;
            static int counter;
            int length() const;
            void move(int dx);
        };
        class Sealed final {};
        const int limit = 3;
        const char* label;
        char* const fixed = 0;
        enum Color { Red, Green };
        typedef Point Location;
        using Area = Point;
        }
        using namespace geo;
        DECLARE_STRUCT(Made)
        #ifdef FEATURE
        struct Enabled {};
        #else
        struct Disabled {};
        #endif
        void geo::Point::move(int dx) {
            struct Local {};
            x += dx;
        }
        int main() { return 0; }
        """;

    @Test
    public void declarationsAreIndexedWithoutParsing(Application application, ProjectManager projectManager) throws Exception {
        Path directory = Files.createTempDirectory("consulo-cpp-it-stubs");
        Path source = directory.resolve("shapes.cpp");
        Files.writeString(source, SOURCE);

        Project project = openProject(application, projectManager, directory, Map.of("FEATURE", "1"));
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source);
        assertNotNull(file);

        ReadAction.run(() -> {
            GlobalSearchScope scope = GlobalSearchScope.fileScope(project, file);
            List<String> missingTypes = new ArrayList<>();
            for (String type : List.of("Point", "Color", "Location", "Area", "Made", "Enabled")) {
                if (StubIndex.getElements(CStubIndexKeys.TYPE_BY_NAME, type, project, scope, CPsiNameElementOwner.class).isEmpty()) {
                    missingTypes.add(type);
                }
            }
            assertTrue(missingTypes.isEmpty(), () -> "types not indexed: " + missingTypes);
            // the keys are of every project indexed: what is not declared is looked up in the file
            assertTrue(StubIndex.getElements(CStubIndexKeys.TYPE_BY_NAME, "Disabled", project, scope, CPsiNameElementOwner.class).isEmpty(),
                "the #else branch is not compiled with FEATURE");
            assertTrue(StubIndex.getElements(CStubIndexKeys.TYPE_BY_NAME, "Local", project, scope, CPsiNameElementOwner.class).isEmpty(),
                "a class in a function body has no stub");

            List<String> missingSymbols = new ArrayList<>();
            for (String symbol : List.of("geo", "Point", "x", "move", "Red", "Green", "main")) {
                if (StubIndex.getElements(CStubIndexKeys.SYMBOL_BY_NAME, symbol, project, scope, CPsiNameElementOwner.class).isEmpty()) {
                    missingSymbols.add(symbol);
                }
            }
            assertTrue(missingSymbols.isEmpty(), () -> "symbols not indexed: " + missingSymbols);

            PsiFile psiFile = PsiManager.getInstance(project).findFile(file);
            assertNotNull(psiFile);
            PsiFile cFile = psiFile.getViewProvider().getPsi(CLanguage.INSTANCE);
            assertFalse(((PsiFileImpl) cFile).isContentsLoaded(), "nothing has parsed the file yet");

            // the forward declaration of Point has a stub, but is not found by the name
            CPsiNamedStubElementImpl point = single(StubIndex.getElements(CStubIndexKeys.TYPE_BY_NAME, "Point", project, scope, CPsiNameElementOwner.class));
            assertEquals("Point", point.getName());
            assertEquals("geo", point.containerName());

            CPsiNamedStubElementImpl move = (CPsiNamedStubElementImpl) StubIndex.getElements(CStubIndexKeys.SYMBOL_BY_NAME, "move", project, scope, CPsiNameElementOwner.class)
                .stream().filter(element -> ((CPsiNamedStubElementImpl) element).containerName().equals("geo::Point")).findFirst().orElseThrow();
            assertNotNull(move);

            List<String> declared = new ArrayList<>();
            for (CPsiDeclaration declaration : ((CPsiFile) cFile).getDeclarations()) {
                declared.add(String.valueOf(declaration.getName()));
            }
            assertFalse(((PsiFileImpl) cFile).isContentsLoaded(), "the declarations of the file come of its stubs");

            // the icons of a Go to Class item, of a project view node and of the file
            assertNotNull(IconDescriptorUpdaters.getIcon(point, 0));
            assertNotNull(IconDescriptorUpdaters.getIcon(move, 0));
            IconDescriptorUpdaters.getIcon(cFile, 0);
            assertFalse(((PsiFileImpl) cFile).isContentsLoaded(), "the icons come of the stubs");

            // the access of a member: of its section, else the default of a class or a struct
            assertEquals(CMemberAccess.PRIVATE, accessOfStub(project, scope, "hidden"));
            assertEquals(CMemberAccess.PROTECTED, accessOfStub(project, scope, "guarded"));
            assertEquals(CMemberAccess.PUBLIC, accessOfStub(project, scope, "x"));
            assertEquals(CMemberAccess.PUBLIC, accessOfStub(project, scope, "value"));
            assertEquals(null, accessOfStub(project, scope, "main"));
            assertFalse(((PsiFileImpl) cFile).isContentsLoaded(), "the access comes of the stubs");

            // the static and final marks
            assertTrue(stubOf(project, scope, "counter").isStatic());
            assertFalse(stubOf(project, scope, "x").isStatic());
            assertTrue(stubOf(project, scope, "length").isConstant(), "a const member function");
            for (CPsiNameElementOwner moveElement : StubIndex.getElements(CStubIndexKeys.SYMBOL_BY_NAME, "move", project, scope, CPsiNameElementOwner.class)) {
                assertFalse(((CPsiNamedStubElementImpl) moveElement).getGreenStub().isConstant(), "the declaration and the definition of move");
            }
            assertTrue(stubOf(project, scope, "Sealed").isConstant(), "a final class");
            assertTrue(stubOf(project, scope, "limit").isConstant(), "a const variable");
            assertFalse(stubOf(project, scope, "label").isConstant(), "a pointer to const");
            assertTrue(stubOf(project, scope, "fixed").isConstant(), "a const pointer");
            assertFalse(((PsiFileImpl) cFile).isContentsLoaded(), "the marks come of the stubs");

            // the offset navigation opens is of the stub; the tree, parsed now, is bound to the elements found of the stubs
            int offset = point.getTextOffset();
            assertFalse(((PsiFileImpl) cFile).isContentsLoaded());
            assertEquals(SOURCE.indexOf("Point {"), offset);
            assertEquals("Point", point.getNameIdentifier().getText());
            assertTrue(((PsiFileImpl) cFile).isContentsLoaded());
            assertEquals("Point", point.getNameIdentifier().getText());
            for (String member : List.of("hidden", "guarded", "x", "value", "main", "counter", "length", "Sealed", "limit", "label", "fixed")) {
                CPsiNamedStubElementImpl element = single(StubIndex.getElements(CStubIndexKeys.SYMBOL_BY_NAME, member, project, scope, CPsiNameElementOwner.class));
                assertEquals(element.getGreenStub().getAccess(), CDeclarations.accessOf(element), member);
                assertEquals(element.getGreenStub().isStatic(), CDeclarations.isStatic(element), member);
                assertEquals(element.getGreenStub().isConstant(), CDeclarations.isConstant(element), member);
            }
            assertEquals(declared.size(), ((CPsiFile) cFile).getDeclarations().length, declared::toString);

            CPsiNamedStubElementImpl made = single(StubIndex.getElements(CStubIndexKeys.TYPE_BY_NAME, "Made", project, scope, CPsiNameElementOwner.class));
            assertEquals("Made", made.getName());
        });
    }

    /**
     * What a click on a name of a header resolves to is of the header's stubs: the header is not parsed, and the target
     * opens where its name is.
     */
    @Test
    public void resolveIntoHeaderWithoutParsingIt(Application application, ProjectManager projectManager) throws Exception {
        Path directory = Files.createTempDirectory("consulo-cpp-it-stubs-resolve");
        String header = """
            #pragma once
            #define DECLARE_STRUCT(Name) struct Name { int value; };
            namespace game {
            class Actor {
            public:
                int health;
                void tick(float delta);
            };
            inline namespace v1 {
            struct Pawn {};
            }
            enum Team { Red, Blue };
            class World {
            public:
                int time;
            };
            World* getWorld();
            extern Actor gActor;
            template <typename T>
            struct Box {
                T value;
                T get() const;
            };
            struct Derived : Actor {
                using Actor::tick;
            };
            extern Box<Actor> gBox;
            extern Derived gDerived;
            }
            DECLARE_STRUCT(Made)
            using namespace game;
            """;
        String source = """
            #include "actor.h"
            void run() {
                Actor actor;
                game::Pawn pawn;
                Made made;
                Team team = Blue;
                getWorld()->time;
                gActor.health;
                gBox.value.health;
                gBox.get().health;
                gDerived.tick(1.0f);
            }
            """;
        Files.writeString(directory.resolve("actor.h"), header);
        Files.writeString(directory.resolve("main.cpp"), source);

        Project project = openProject(application, projectManager, directory, Map.of());
        VirtualFile headerFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory.resolve("actor.h"));
        VirtualFile sourceFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory.resolve("main.cpp"));
        assertNotNull(headerFile);
        assertNotNull(sourceFile);

        ReadAction.run(() -> {
            PsiFile headerC = PsiManager.getInstance(project).findFile(headerFile).getViewProvider().getPsi(CLanguage.INSTANCE);
            PsiFile sourceC = PsiManager.getInstance(project).findFile(sourceFile).getViewProvider().getPsi(CLanguage.INSTANCE);
            String text = sourceC.getText();
            for (String[] use : new String[][]{{"Actor actor", "Actor {"}, {"Pawn pawn", "Pawn {"}, {"Made made", "Made)"}, {"Blue;", "Blue }"}, {"time;", "time;"}, {"health;", "health;"}, {"value.health", "value;\n    T get"}, {"health;\n    gBox.get", "health;"},
                {"get().health", "get() const"}, {"health;\n    gDerived", "health;"}, {"tick(1.0f)", "tick(float"}}) {
                PsiReference reference = sourceC.findReferenceAt(text.indexOf(use[0]));
                assertNotNull(reference, use[0]);
                PsiElement target = reference.resolve();
                assertNotNull(target, () -> "resolves: " + use[0]);
                assertEquals(headerC, target.getContainingFile(), use[0]);
                // where navigation opens it: of the stub
                assertEquals(header.indexOf(use[1]), target.getTextOffset(), use[0]);
                assertFalse(((PsiFileImpl) headerC).isContentsLoaded(), "the header is not parsed to resolve " + use[0]);
            }
        });
    }

    /**
     * {@code #include COMPILED_PLATFORM_HEADER(Platform.h)} of Unreal reaches {@code Linux/LinuxPlatform.h}: its macros are
     * defined after it, and what it declares resolves.
     */
    @Test
    public void computedIncludeIsFollowed(Application application, ProjectManager projectManager) throws Exception {
        Path directory = Files.createTempDirectory("consulo-cpp-it-computed-include");
        Files.createDirectories(directory.resolve("Linux"));
        Files.writeString(directory.resolve("Linux/LinuxPlatform.h"), "#define PLATFORM_DESKTOP 1\nstruct FLinuxPlatformTypes {};\n");
        String source = """
            #define UE_PRIVATE_JOIN(A, B) A##B
            #define UE_JOIN(A, B) UE_PRIVATE_JOIN(A, B)
            #define UE_PRIVATE_STRINGIZE(X) #X
            #define UE_STRINGIZE(X) UE_PRIVATE_STRINGIZE(X)
            #define PLATFORM_HEADER_NAME UBT_COMPILED_PLATFORM
            #define COMPILED_PLATFORM_HEADER(Suffix) UE_STRINGIZE(UE_JOIN(PLATFORM_HEADER_NAME/PLATFORM_HEADER_NAME, Suffix))
            #include COMPILED_PLATFORM_HEADER(Platform.h)
            #ifndef PLATFORM_DESKTOP
            	#error "PLATFORM_DESKTOP must be defined"
            #endif
            FLinuxPlatformTypes types;
            """;
        Files.writeString(directory.resolve("Platform.h"), source);
        Project project = openProject(application, projectManager, directory, Map.of("UBT_COMPILED_PLATFORM", "Linux"));
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory.resolve("Platform.h"));
        assertNotNull(file);
        ReadAction.run(() -> {
            PsiFile cFile = PsiManager.getInstance(project).findFile(file).getViewProvider().getPsi(CLanguage.INSTANCE);
            assertTrue(PsiTreeUtil.findChildrenOfType(cFile, PsiErrorElement.class).isEmpty(), () -> DebugUtil.psiToString(cFile, true));
            PsiReference reference = cFile.findReferenceAt(source.indexOf("FLinuxPlatformTypes types"));
            assertNotNull(reference);
            PsiElement target = reference.resolve();
            assertNotNull(target, "the type of the computed include resolves");
            assertEquals("LinuxPlatform.h", target.getContainingFile().getName());
        });
    }

    private static CDeclarationStub stubOf(Project project, GlobalSearchScope scope, String name) {
        return single(StubIndex.getElements(CStubIndexKeys.SYMBOL_BY_NAME, name, project, scope, CPsiNameElementOwner.class)).getGreenStub();
    }

    private static @org.jspecify.annotations.Nullable CMemberAccess accessOfStub(Project project, GlobalSearchScope scope, String name) {
        CPsiNamedStubElementImpl element = single(StubIndex.getElements(CStubIndexKeys.SYMBOL_BY_NAME, name, project, scope, CPsiNameElementOwner.class));
        return element.getGreenStub().getAccess();
    }

    private static CPsiNamedStubElementImpl single(Collection<CPsiNameElementOwner> elements) {
        // the message is lazy: the text of an element would parse its file
        assertEquals(1, elements.size(), elements::toString);
        return (CPsiNamedStubElementImpl) elements.iterator().next();
    }

    private static Project openProject(Application application, ProjectManager projectManager, Path directory, Map<String, String> defines)
        throws Exception {
        Project project = projectManager.openProjectAsync(directory, application.getLastUIAccess(), new ProjectOpenContext())
            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(project);
        VirtualFile directoryFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
        assertNotNull(directoryFile);
        WriteAction.run(() -> {
            ModifiableModuleModel moduleModel = ModuleManager.getInstance(project).getModifiableModel();
            Module module = moduleModel.newModule("main", directory.toString());
            moduleModel.commit();
            ModifiableRootModel rootModel = ModuleRootManager.getInstance(module).getModifiableModel();
            rootModel.addContentEntry(directoryFile);
            CDefaultMutableModuleExtension extension = rootModel.getExtensionWithoutCheck(CDefaultMutableModuleExtension.class);
            assertNotNull(extension);
            extension.setEnabled(true);
            extension.setDefines(defines);
            rootModel.commit();
        });
        CountDownLatch smart = new CountDownLatch(1);
        DumbService.getInstance(project).runWhenSmart(smart::countDown);
        assertTrue(smart.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "project must reach smart mode");
        return project;
    }
}
