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
import consulo.cpp.lang.psi.CPsiNameElementOwner;
import consulo.cpp.lang.psi.impl.CPsiNamedStubElementImpl;
import consulo.cpp.lang.psi.stub.CStubIndexKeys;
import consulo.cpp.moduleAware.CFileOptions;
import consulo.language.psi.scope.GlobalSearchScope;
import consulo.language.psi.stub.ObjectStubTree;
import consulo.language.psi.stub.StubElement;
import consulo.language.psi.stub.StubIndex;
import consulo.language.psi.stub.StubTreeLoader;
import consulo.language.impl.DebugUtil;
import consulo.language.impl.psi.PsiFileImpl;
import consulo.it.HeadlessApplicationExtension;
import consulo.language.psi.PsiErrorElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiManager;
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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * How long indexing an Unreal engine takes, and how long parsing its headers to their C++ tree would - the price of
 * declaration stubs. Runs where {@code -Dunreal.compileCommands} names the {@code compile_commands.json} of a project
 * built with the engine; the module is the engine's {@code Engine/Source/Runtime} without its private and third party
 * directories, as the Unreal import makes it a library, with the options of the project's source seeing the most of it.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
@ExtendWith(HeadlessApplicationExtension.class)
public class UnrealParseTimingTest {
    private static final long TIMEOUT_SECONDS = 3600;

    private static final Set<String> EXCLUDED = Set.of("Private", "ThirdParty", "Programs", "Tests");

    @Test
    public void parseEngineHeaders(Application application, ProjectManager projectManager) throws Exception {
        String database = System.getProperty("unreal.compileCommands");
        assumeTrue(database != null && Files.isRegularFile(Path.of(database)), "no -Dunreal.compileCommands");

        Command command = firstSource(Path.of(database));
        CCompilerKind kind = CCompilerInfo.detectKind(command.compiler(), Map.of());
        CCompilerSwitches switches = CCompilerSwitches.parse(kind, command.arguments(), command.directory());
        CCompilerInfo info = CCompilerInfo.collect(command.compiler(), kind, switches, true, command.directory(), Map.of());
        assertNotNull(info, "the compiler of " + command.file() + " runs");
        CFileOptions options = info.toFileOptions(switches);
        // -Dunreal.forceInclude: the source of a precompiled header, as UBT force-includes it - UE headers are not self-contained
        String forceInclude = System.getProperty("unreal.forceInclude");
        if (forceInclude != null) {
            List<String> forced = new ArrayList<>(options.forcedIncludes());
            forced.add(forceInclude);
            options = new CFileOptions(options.defines(), options.includePaths(), forced, options.cppStandard(), options.cStandard(), null);
        }
        System.out.println("TIMING options: " + options.defines().size() + " defines, " + options.includePaths().size() + " include paths, forced " + options.forcedIncludes());

        Path runtime = Path.of(System.getProperty("unreal.root", command.directory().resolve("Runtime").toString())).normalize();
        assertTrue(Files.isDirectory(runtime), runtime.toString());
        List<Path> excluded = new ArrayList<>();
        List<Path> headers = new ArrayList<>();
        collect(runtime, excluded, headers);
        Collections.sort(headers);
        int limit = Integer.getInteger("unreal.limit", headers.size());
        System.out.println("TIMING " + runtime + ": " + headers.size() + " headers, " + excluded.size() + " excluded directories");

        Path directory = Files.createTempDirectory("consulo-cpp-it-unreal");
        long started = System.nanoTime();
        Project project = openProject(application, projectManager, directory, runtime, excluded, options);
        long indexed = System.nanoTime();
        System.out.println("TIMING index " + (indexed - started) / 1_000_000 + " ms");
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(300);
        }
        System.out.println("TIMING heap after indexing: " + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024) + " MB");
        ReadAction.run(() -> {
            GlobalSearchScope scope = GlobalSearchScope.allScope(project);
            int types = StubIndex.getInstance().getAllKeys(CStubIndexKeys.TYPE_BY_NAME, project).size();
            int symbols = StubIndex.getInstance().getAllKeys(CStubIndexKeys.SYMBOL_BY_NAME, project).size();
            System.out.println("TIMING stubs: " + types + " type names, " + symbols + " symbol names");
            for (String name : List.of("AActor", "UObject", "FVector2f", "TArray", "UWorld")) {
                for (CPsiNameElementOwner element : StubIndex.getElements(CStubIndexKeys.TYPE_BY_NAME, name, project, scope, CPsiNameElementOwner.class)) {
                    System.out.println("TIMING stub " + name + " in " + element.getContainingFile().getVirtualFile().getPath()
                        + " container '" + ((CPsiNamedStubElementImpl) element).containerName() + "'");
                }
            }
        });

        // -Dunreal.compareStubs=Engine/Classes/GameFramework/Actor.h,...: the stubs of the index against those built anew of the tree
        String compare = System.getProperty("unreal.compareStubs");
        if (compare != null) {
            for (String relative : compare.split(",")) {
                VirtualFile file = LocalFileSystem.getInstance().findFileByNioFile(runtime.resolve(relative));
                assertNotNull(file, relative);
                ReadAction.run(() -> {
                    ObjectStubTree<?> indexedTree = StubTreeLoader.getInstance().readFromVFile(project, file);
                    String indexedText = indexedTree == null ? "<none>" : DebugUtil.stubTreeToString(indexedTree.getRoot());
                    String builtText = contentTextOf(project, file);
                    PsiFile real = PsiManager.getInstance(project).findFile(file).getViewProvider().getPsi(CLanguage.INSTANCE);
                    System.out.println("TIMING options real: " + describe(consulo.cpp.moduleAware.CDefineEnv.optionsFor(real))
                        + " version " + consulo.cpp.lang.version.CLanguageVersions.of(real).getId());
                    try {
                        consulo.language.impl.internal.psi.stub.FileContentImpl content =
                            new consulo.language.impl.internal.psi.stub.FileContentImpl(file, file.contentsToByteArray());
                        content.setProject(project);
                        PsiFile contentPsi = content.getPsiFile().getViewProvider().getPsi(CLanguage.INSTANCE);
                        System.out.println("TIMING options content: " + describe(consulo.cpp.moduleAware.CDefineEnv.optionsFor(contentPsi))
                            + " version " + consulo.cpp.lang.version.CLanguageVersions.of(contentPsi).getId());
                    }
                    catch (java.io.IOException e) {
                        throw new RuntimeException(e);
                    }
                    String contentText;
                    try {
                        consulo.language.impl.internal.psi.stub.FileContentImpl content =
                            new consulo.language.impl.internal.psi.stub.FileContentImpl(file, file.contentsToByteArray());
                        content.setProject(project);
                        consulo.language.psi.stub.Stub contentStub = consulo.language.psi.stub.StubTreeBuilder.buildStubTree(content);
                        contentText = contentStub == null ? "<none>" : DebugUtil.stubTreeToString(contentStub);
                    }
                    catch (java.io.IOException e) {
                        throw new RuntimeException(e);
                    }
                    System.out.println("TIMING compare " + relative + ": tree " + (indexedText.equals(builtText) ? "same" : "DIFFERENT")
                        + ", as indexing builds it " + (indexedText.equals(contentText) ? "same" : "DIFFERENT")
                        + " (" + indexedText.split("\n").length + " indexed, " + builtText.split("\n").length + " tree, " + contentText.split("\n").length + " indexing)");
                    // the tree of the file itself, bound to the stubs of the index: the platform reports a mismatch
                    real.getNode().getFirstChildNode();
                    System.out.println("TIMING compare " + relative + ": the tree binds to the index stubs");
                    if (!indexedText.equals(builtText)) {
                        java.nio.file.Path out = Path.of(System.getProperty("java.io.tmpdir"), "stubs-" + file.getName());
                        try {
                            Files.writeString(Path.of(out + ".indexed"), indexedText);
                            Files.writeString(Path.of(out + ".built"), builtText);
                        }
                        catch (java.io.IOException e) {
                            throw new RuntimeException(e);
                        }
                        System.out.println("TIMING compare written to " + out);
                    }
                });
            }
        }

        long total = 0;
        long slowest = 0;
        String slowestName = "";
        int errors = 0;
        int filesWithErrors = 0;
        int parsed = 0;
        List<String> worst = new ArrayList<>();
        for (Path header : headers.subList(0, Math.min(limit, headers.size()))) {
            VirtualFile file = LocalFileSystem.getInstance().findFileByNioFile(header);
            if (file == null) {
                continue;
            }
            long[] took = new long[1];
            int fileErrors = ReadAction.compute(() -> {
                PsiFile psi = PsiManager.getInstance(project).findFile(file);
                if (psi == null) {
                    return 0;
                }
                PsiFile cFile = psi.getViewProvider().getPsi(CLanguage.INSTANCE);
                long start = System.nanoTime();
                int count = PsiTreeUtil.collectElementsOfType(cFile, PsiErrorElement.class).size();
                took[0] = System.nanoTime() - start;
                return count;
            });
            parsed++;
            total += took[0];
            if (took[0] > slowest) {
                slowest = took[0];
                slowestName = header.toString();
            }
            errors += fileErrors;
            if (fileErrors > 0) {
                filesWithErrors++;
                if (worst.size() < 40) {
                    worst.add(fileErrors + " " + runtime.relativize(header));
                }
            }
            if (parsed % 500 == 0) {
                System.out.println("TIMING parsed " + parsed + ": " + total / 1_000_000 + " ms");
            }
        }
        System.out.println("TIMING parse " + parsed + " headers: " + total / 1_000_000 + " ms, " + (parsed == 0 ? 0 : total / parsed / 1_000) + " us average, slowest "
            + slowest / 1_000_000 + " ms " + slowestName);
        System.out.println("TIMING errors " + errors + " in " + filesWithErrors + " files");
        for (String line : worst) {
            System.out.println("TIMING error file " + line);
        }
    }

    private static String describe(consulo.cpp.moduleAware.CPreprocessorOptions options) {
        return options.defines().size() + " defines, " + options.includePaths().size() + " include paths, " + options.forcedIncludes().size() + " forced";
    }

    /**
     * The stubs of the file parsed anew, as indexing parses it.
     */
    private static String contentTextOf(Project project, VirtualFile file) {
        try {
            consulo.language.impl.internal.psi.stub.FileContentImpl content =
                new consulo.language.impl.internal.psi.stub.FileContentImpl(file, file.contentsToByteArray());
            content.setProject(project);
            consulo.language.psi.stub.Stub stub = consulo.language.psi.stub.StubTreeBuilder.buildStubTree(content);
            return stub == null ? "<none>" : DebugUtil.stubTreeToString(stub);
        }
        catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * The memory indexing an existing project - a copy of the configuration of an imported Unreal project - takes:
     * {@code -Dunreal.projectDir}, the live heap printed every 30 seconds while it indexes.
     */
    @Test
    public void indexExistingProject(Application application, ProjectManager projectManager) throws Exception {
        String directory = System.getProperty("unreal.projectDir");
        assumeTrue(directory != null && Files.isDirectory(Path.of(directory, ".consulo")), "no -Dunreal.projectDir");
        Thread monitor = new Thread(() -> {
            long start = System.nanoTime();
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(30_000);
                }
                catch (InterruptedException e) {
                    return;
                }
                Runtime runtime = Runtime.getRuntime();
                System.out.println("TIMING heap at " + (System.nanoTime() - start) / 1_000_000_000 + " s: "
                    + (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024) + " MB used");
            }
        }, "heap monitor");
        monitor.setDaemon(true);
        monitor.start();
        long started = System.nanoTime();
        Project project = projectManager.openProjectAsync(Path.of(directory), application.getLastUIAccess(), new ProjectOpenContext())
            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(project);
        CountDownLatch smart = new CountDownLatch(1);
        DumbService.getInstance(project).runWhenSmart(smart::countDown);
        assertTrue(smart.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "project must reach smart mode");
        System.out.println("TIMING project index " + (System.nanoTime() - started) / 1_000_000 + " ms");
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(300);
        }
        System.out.println("TIMING heap after indexing: " + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024) + " MB");
        monitor.interrupt();
    }

    private record Command(Path compiler, List<String> arguments, Path directory, String file) {
    }

    /**
     * The command of the project's own source - not a generated one - with the most include directories: that of the
     * game module, which sees the most of the engine.
     */
    @SuppressWarnings("unchecked")
    private static Command firstSource(Path database) throws Exception {
        String text = Files.readString(database);
        List<Map<String, Object>> entries = (List<Map<String, Object>>) new com.google.gson.Gson().fromJson(text, List.class);
        Command best = null;
        int bestPaths = -1;
        for (Map<String, Object> entry : entries) {
            String file = (String) entry.get("file");
            String filter = System.getProperty("unreal.sourceFilter");
            if (file.contains("/Intermediate/") || filter != null && !file.contains(filter)) {
                continue;
            }
            List<String> arguments = tokenize((String) entry.get("command"));
            Command command = new Command(Path.of(arguments.get(0)), arguments.subList(1, arguments.size()), Path.of((String) entry.get("directory")), file);
            int paths = CCompilerSwitches.parse(CCompilerKind.CLANG, command.arguments(), command.directory()).includePaths().size();
            if (paths > bestPaths) {
                best = command;
                bestPaths = paths;
            }
        }
        if (best == null) {
            throw new AssertionError("no source in " + database);
        }
        return best;
    }

    private static List<String> tokenize(String command) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (char c : command.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
                any = true;
            }
            else if (!quoted && Character.isWhitespace(c)) {
                if (any) {
                    result.add(current.toString());
                    current.setLength(0);
                    any = false;
                }
            }
            else {
                current.append(c);
                any = true;
            }
        }
        if (any) {
            result.add(current.toString());
        }
        return result;
    }

    private static void collect(Path directory, List<Path> excluded, List<Path> headers) throws Exception {
        try (Stream<Path> children = Files.list(directory)) {
            for (Path child : children.toList()) {
                if (Files.isDirectory(child)) {
                    if (EXCLUDED.contains(child.getFileName().toString())) {
                        excluded.add(child);
                    }
                    else {
                        collect(child, excluded, headers);
                    }
                }
                else {
                    String name = child.getFileName().toString();
                    if (name.endsWith(".h") || name.endsWith(".hpp") || name.endsWith(".inl")) {
                        headers.add(child);
                    }
                }
            }
        }
    }

    private static Project openProject(Application application,
                                       ProjectManager projectManager,
                                       Path directory,
                                       Path runtime,
                                       List<Path> excluded,
                                       CFileOptions options) throws Exception {
        Project project = projectManager.openProjectAsync(directory, application.getLastUIAccess(), new ProjectOpenContext())
            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(project);
        VirtualFile root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(runtime);
        assertNotNull(root);
        VirtualFile directoryFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
        assertNotNull(directoryFile);
        WriteAction.run(() -> {
            ModifiableModuleModel moduleModel = ModuleManager.getInstance(project).getModifiableModel();
            Module module = moduleModel.newModule("game", directory.toString());
            moduleModel.commit();
            ModifiableRootModel rootModel = ModuleRootManager.getInstance(module).getModifiableModel();
            rootModel.addContentEntry(directoryFile);
            CDefaultMutableModuleExtension extension = rootModel.getExtensionWithoutCheck(CDefaultMutableModuleExtension.class);
            assertNotNull(extension);
            extension.setEnabled(true);
            extension.setDefines(options.defines());
            extension.setIncludePaths(options.includePaths());
            extension.setForcedIncludes(options.forcedIncludes());

            // as the Unreal import attaches the engine
            Library library = rootModel.getModuleLibraryTable().createLibrary("Unreal Engine");
            Library.ModifiableModel libraryModel = library.getModifiableModel();
            libraryModel.addRoot(root, BinariesOrderRootType.ID);
            libraryModel.addRoot(root, SourcesOrderRootType.ID);
            for (Path path : excluded) {
                libraryModel.addExcludedRoot(root.getUrl() + "/" + runtime.relativize(path).toString().replace('\\', '/'));
            }
            libraryModel.commit();
            rootModel.commit();
        });
        CountDownLatch smart = new CountDownLatch(1);
        DumbService.getInstance(project).runWhenSmart(smart::countDown);
        assertTrue(smart.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "project must reach smart mode");
        return project;
    }
}
