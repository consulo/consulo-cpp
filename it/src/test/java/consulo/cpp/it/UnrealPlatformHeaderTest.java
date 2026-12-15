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
import consulo.content.base.BinariesOrderRootType;
import consulo.content.base.SourcesOrderRootType;
import consulo.content.library.Library;
import consulo.cpp.compiler.CCompilerInfo;
import consulo.cpp.compiler.CCompilerKind;
import consulo.cpp.compiler.CCompilerSwitches;
import consulo.cpp.lang.CLanguage;
import consulo.cpp.module.extension.CDefaultMutableModuleExtension;
import consulo.cpp.moduleAware.CFileOptions;
import consulo.cpp.lang.psi.resolve.CIncludedDeclarations;
import consulo.language.impl.psi.PsiFileImpl;
import consulo.language.psi.PsiNavigationSupport;
import consulo.navigation.Navigatable;
import consulo.navigation.OpenFileDescriptor;
import consulo.it.AllowLogError;
import consulo.it.HeadlessApplicationExtension;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiErrorElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiManager;
import consulo.language.psi.PsiReference;
import consulo.language.psi.util.PsiTreeUtil;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@code HAL/Platform.h} of an Unreal engine - {@code -Dunreal.engine} names its directory - parsed as a game module
 * sees it: its {@code #include COMPILED_PLATFORM_HEADER(Platform.h)} reaches {@code Linux/LinuxPlatform.h}, its
 * {@code #error} directives are no C, and navigating to its types opens the platform headers where they are - without
 * the tree of any header being built.
 *
 * @author VISTALL
 * @since 2026-12-15
 */
@ExtendWith(HeadlessApplicationExtension.class)
@AllowLogError({
    "consulo.virtualFileSystem.internal.BaseVirtualFileManager",
    "consulo.application.impl.internal.BaseApplication",
    "consulo.ui.ex.impl.internal.action.ActionManagerImpl"
})
public class UnrealPlatformHeaderTest {
    private static final long TIMEOUT_SECONDS = 600;

    @Test
    public void platformHeaderParsesAndResolves(Application application, ProjectManager projectManager) throws Exception {
        String engine = System.getProperty("unreal.engine");
        assumeTrue(engine != null, "no -Dunreal.engine");
        Path core = Path.of(engine, "Engine/Source/Runtime/Core/Public");
        Path platformHeader = core.resolve("HAL/Platform.h");
        assumeTrue(Files.isRegularFile(platformHeader), "no " + platformHeader);
        Path compiler = Path.of("/usr/bin/clang++");
        assumeTrue(Files.isExecutable(compiler), "no clang++");

        // as UBT compiles a Linux editor module: clang's own macros, then the platform UBT names
        CCompilerSwitches switches = CCompilerSwitches.parse(CCompilerKind.CLANG, List.of("-x", "c++", "-std=c++20"));
        CCompilerInfo info = CCompilerInfo.collect(compiler, CCompilerKind.CLANG, switches, true, null, Map.of());
        assertNotNull(info);
        CFileOptions compilerOptions = info.toFileOptions(switches);
        Map<String, String> defines = new LinkedHashMap<>(compilerOptions.defines());
        defines.put("UBT_COMPILED_PLATFORM", "Linux");
        defines.put("PLATFORM_LINUX", "1");
        defines.put("PLATFORM_UNIX", "1");
        defines.put("WITH_EDITOR", "1");
        defines.put("UE_BUILD_DEVELOPMENT", "1");
        defines.put("CORE_API", "");
        List<String> includePaths = new ArrayList<>();
        includePaths.add(core.toString());
        includePaths.addAll(compilerOptions.includePaths());

        Path directory = Files.createTempDirectory("consulo-cpp-it-unreal-platform");
        Project project = openProject(application, projectManager, directory, core, defines, includePaths);
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(platformHeader);
        assertNotNull(file);

        ReadAction.run(() -> {
            PsiFile cFile = PsiManager.getInstance(project).findFile(file).getViewProvider().getPsi(CLanguage.INSTANCE);
            List<String> errors = new ArrayList<>();
            String text = cFile.getText();
            for (PsiErrorElement error : PsiTreeUtil.findChildrenOfType(cFile, PsiErrorElement.class)) {
                int offset = error.getTextOffset();
                int line = (int) text.substring(0, Math.min(offset, text.length())).chars().filter(c -> c == '\n').count() + 1;
                String lineText = text.lines().skip(line - 1).findFirst().orElse("").trim();
                errors.add(line + ": " + error.getErrorDescriptionValue().get() + " | " + lineText);
            }
            assertTrue(errors.isEmpty(), () -> errors.size() + " parse errors:\n" + String.join("\n", errors.subList(0, Math.min(40, errors.size()))));

            // typedef FPlatformTypes::uint8 uint8; - FPlatformTypes is the typedef of Unix/UnixPlatform.h, which
            // Linux/LinuxPlatform.h includes: reached through the computed include only; uint8 is the member of
            // FGenericPlatformTypes, the base of FUnixPlatformTypes
            List<VirtualFile> headers = CIncludedDeclarations.includedFiles(cFile);
            assertTrue(headers.stream().anyMatch(header -> header.getName().equals("LinuxPlatform.h")), "the computed include is followed");
            navigate(project, cFile, text.indexOf("FPlatformTypes::uint8"), "UnixPlatform.h", "typedef FUnixPlatformTypes FPlatformTypes", "FPlatformTypes;", headers);
            navigate(project, cFile, text.indexOf("uint8", text.indexOf("FPlatformTypes::uint8")), "GenericPlatform.h", "typedef unsigned char", "uint8;", headers);
        });
    }

    /**
     * What a Ctrl+click at {@code offset} does - resolve the reference, and open the file of the target where its name is
     * - without building the tree of any header: the file and the offset are of the stubs.
     */
    private static void navigate(Project project, PsiFile cFile, int offset, String targetFile, String lineStart, String nameStart, List<VirtualFile> headers) {
        PsiReference reference = cFile.findReferenceAt(offset);
        assertNotNull(reference, () -> "a reference at " + offset);
        PsiElement target = reference.resolve();
        assertNotNull(target, () -> reference.getCanonicalText() + " resolves");
        Navigatable navigatable = PsiNavigationSupport.getInstance().getDescriptor(target);
        assertTrue(navigatable instanceof OpenFileDescriptor, () -> "opens a file: " + navigatable);
        OpenFileDescriptor descriptor = (OpenFileDescriptor) navigatable;
        assertEquals(targetFile, descriptor.getFile().getName());
        String targetText;
        try {
            targetText = new String(descriptor.getFile().contentsToByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        }
        catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        int line = targetText.indexOf(lineStart);
        assertTrue(line >= 0, lineStart);
        assertEquals(targetText.indexOf(nameStart, line), descriptor.getOffset(), () -> "opens at the name in " + targetFile);

        List<String> parsed = new ArrayList<>();
        for (VirtualFile header : headers) {
            PsiFile headerFile = PsiManager.getInstance(project).findFile(header);
            PsiFile headerC = headerFile == null ? null : headerFile.getViewProvider().getPsi(CLanguage.INSTANCE);
            if (headerC instanceof PsiFileImpl impl && impl.isContentsLoaded()) {
                parsed.add(header.getName());
            }
        }
        assertTrue(parsed.isEmpty(), () -> "navigating to " + reference.getCanonicalText() + " built the trees of " + parsed);
    }

    private static Project openProject(Application application,
                                       ProjectManager projectManager,
                                       Path directory,
                                       Path engineHeaders,
                                       Map<String, String> defines,
                                       List<String> includePaths) throws Exception {
        Project project = projectManager.openProjectAsync(directory, application.getLastUIAccess(), new ProjectOpenContext())
            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(project);
        VirtualFile directoryFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
        VirtualFile engineRoot = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(engineHeaders);
        assertNotNull(directoryFile);
        assertNotNull(engineRoot);
        WriteAction.run(() -> {
            ModifiableModuleModel moduleModel = ModuleManager.getInstance(project).getModifiableModel();
            Module module = moduleModel.newModule("game", directory.toString());
            moduleModel.commit();
            ModifiableRootModel rootModel = ModuleRootManager.getInstance(module).getModifiableModel();
            rootModel.addContentEntry(directoryFile);
            CDefaultMutableModuleExtension extension = rootModel.getExtensionWithoutCheck(CDefaultMutableModuleExtension.class);
            assertNotNull(extension);
            extension.setEnabled(true);
            extension.setDefines(defines);
            extension.setIncludePaths(includePaths);
            // the engine's headers, as the Unreal import attaches them
            Library library = rootModel.getModuleLibraryTable().createLibrary("Unreal Engine");
            Library.ModifiableModel libraryModel = library.getModifiableModel();
            libraryModel.addRoot(engineRoot, BinariesOrderRootType.ID);
            libraryModel.addRoot(engineRoot, SourcesOrderRootType.ID);
            libraryModel.commit();
            rootModel.commit();
        });
        CountDownLatch smart = new CountDownLatch(1);
        DumbService.getInstance(project).runWhenSmart(smart::countDown);
        assertTrue(smart.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "project must reach smart mode");
        return project;
    }
}
