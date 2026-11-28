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
package consulo.cpp.compiler;

import consulo.cpp.lang.version.C11LanguageVersion;
import consulo.cpp.lang.version.C17LanguageVersion;
import consulo.cpp.lang.version.C23LanguageVersion;
import consulo.cpp.lang.version.C89LanguageVersion;
import consulo.cpp.lang.version.C99LanguageVersion;
import consulo.cpp.lang.version.Cpp11LanguageVersion;
import consulo.cpp.lang.version.Cpp14LanguageVersion;
import consulo.cpp.lang.version.Cpp17LanguageVersion;
import consulo.cpp.lang.version.Cpp20LanguageVersion;
import consulo.cpp.lang.version.Cpp23LanguageVersion;
import consulo.cpp.lang.version.Cpp98LanguageVersion;
import consulo.cpp.moduleAware.CFileOptions;
import consulo.logging.Logger;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * What a compiler predefines and where it searches for headers with the switches of a compile, as running it tells:
 * {@code -dM -E -v} of gcc and clang, {@code /PD /EP} and {@code INCLUDE} of MSVC. Running a compiler takes a while,
 * so the results are kept for the compiler, its switches and environment. Blocking: not to be called on the UI thread.
 *
 * @param kind              the compiler family
 * @param defines           the macros predefined with the switches, in the order printed
 * @param includePaths      the directories searched for {@code #include <...>} after those of the switches
 * @param languageVersionId the version the predefined {@code __cplusplus} or {@code __STDC_VERSION__} tells; null when unknown
 * @author VISTALL
 * @since 2026-11-28
 */
public record CCompilerInfo(CCompilerKind kind,
                            Map<String, String> defines,
                            List<String> includePaths,
                            @Nullable String languageVersionId) {
    private static final Logger LOG = Logger.getInstance(CCompilerInfo.class);

    private static final long TIMEOUT_SECONDS = 30;

    public CCompilerInfo {
        defines = Collections.unmodifiableMap(new LinkedHashMap<>(defines));
        includePaths = List.copyOf(includePaths);
    }

    private record Key(String compiler, long stamp, CCompilerKind kind, List<String> switches, boolean cpp, @Nullable String workingDirectory,
                       Map<String, String> environment) {
    }

    private static final Map<Key, CCompilerInfo> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, CCompilerInfo> eldest) {
            return size() > 128;
        }
    };

    /**
     * The family of the compiler: by its name for cl and clang-cl, else by what {@code --version} prints - a wrapper
     * script of a build system answers as the compiler it runs. {@link CCompilerKind#UNKNOWN} when neither tells.
     */
    public static CCompilerKind detectKind(Path compiler, Map<String, String> environment) {
        String name = compiler.getFileName() == null ? "" : compiler.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".exe")) {
            name = name.substring(0, name.length() - 4);
        }
        if (name.equals("cl")) {
            return CCompilerKind.MSVC;
        }
        if (name.equals("clang-cl")) {
            return CCompilerKind.CLANG_CL;
        }
        Output output = run(List.of(compiler.toString(), "--version"), null, environment);
        if (output == null) {
            return CCompilerKind.UNKNOWN;
        }
        String text = output.stdout() + "\n" + output.stderr();
        if (text.contains("Microsoft (R) C/C++")) {
            return CCompilerKind.MSVC;
        }
        if (text.contains("Apple clang") || text.contains("Apple LLVM")) {
            return CCompilerKind.APPLE_CLANG;
        }
        if (text.contains("clang version")) {
            return text.contains("windows-msvc") && name.contains("cl") ? CCompilerKind.CLANG_CL : CCompilerKind.CLANG;
        }
        if (text.contains("Free Software Foundation") || text.contains("(GCC)") || name.contains("gcc") || name.contains("g++")) {
            return CCompilerKind.GCC;
        }
        return CCompilerKind.UNKNOWN;
    }

    /**
     * Runs the compiler as it would preprocess a file of the language with the switches; null when it fails.
     *
     * @param cpp              whether the file is C++, else C; the {@link CCompilerSwitches#language() language} of the
     *                         switches, when they give one, wins
     * @param workingDirectory where it runs, as the switches' relative paths are relative to; null for the current one
     * @param environment      added to the environment of the IDE
     */
    public static @Nullable CCompilerInfo collect(Path compiler,
                                                  CCompilerKind kind,
                                                  CCompilerSwitches switches,
                                                  boolean cpp,
                                                  @Nullable Path workingDirectory,
                                                  Map<String, String> environment) {
        boolean asCpp = switches.language() == null ? cpp : switches.language().equals("c++");
        long stamp = compiler.toFile().lastModified();
        Key key = new Key(compiler.toString(), stamp, kind, switches.probeSwitches(), asCpp,
            workingDirectory == null ? null : workingDirectory.toString(), Map.copyOf(environment));
        synchronized (CACHE) {
            CCompilerInfo known = CACHE.get(key);
            if (known != null) {
                return known;
            }
        }
        CCompilerInfo info = kind == CCompilerKind.MSVC
            ? collectMsvc(compiler, switches, asCpp, workingDirectory, environment)
            : collectGnu(compiler, kind, switches, asCpp, workingDirectory, environment);
        if (info != null) {
            synchronized (CACHE) {
                CACHE.put(key, info);
            }
        }
        return info;
    }

    /**
     * The options a file compiled with the switches is preprocessed with: the compiler's macros, then those of the
     * switches; the directories of the switches searched before the compiler's own; the standard of the switches, else
     * the compiler's default.
     */
    public CFileOptions toFileOptions(CCompilerSwitches switches) {
        Map<String, String> merged = new LinkedHashMap<>(defines);
        for (String undefined : switches.undefines()) {
            merged.remove(undefined);
        }
        merged.putAll(switches.defines());
        List<String> paths = new ArrayList<>(switches.quoteIncludePaths());
        paths.addAll(switches.includePaths());
        paths.addAll(switches.systemIncludePaths());
        for (String path : includePaths) {
            if (!paths.contains(path)) {
                paths.add(path);
            }
        }
        paths.addAll(switches.afterIncludePaths());
        String versionId = CCompilerSwitches.languageVersionIdOf(switches.standard());
        if (versionId == null) {
            versionId = languageVersionId;
        }
        boolean cppVersion = versionId != null && versionId.startsWith("CPP");
        // the sysroot is applied by the compiler to its own directories already
        return new CFileOptions(merged, paths, switches.forcedIncludes(), cppVersion ? versionId : null, cppVersion ? null : versionId, null);
    }

    private static @Nullable CCompilerInfo collectGnu(Path compiler,
                                                      CCompilerKind kind,
                                                      CCompilerSwitches switches,
                                                      boolean cpp,
                                                      @Nullable Path workingDirectory,
                                                      Map<String, String> environment) {
        Path input = null;
        try {
            input = Files.createTempFile("consulo-cpp-probe", cpp ? ".cpp" : ".c");
            List<String> command = new ArrayList<>();
            command.add(compiler.toString());
            command.addAll(switches.probeSwitches());
            if (kind == CCompilerKind.CLANG_CL) {
                command.addAll(List.of(cpp ? "/TP" : "/TC", "/E", "/clang:-dM", "/clang:-v", input.toString()));
            }
            else {
                command.addAll(List.of("-x", cpp ? "c++" : "c", "-E", "-dM", "-v", input.toString()));
            }
            Output output = run(command, workingDirectory, environment);
            if (output == null) {
                return null;
            }
            Map<String, String> defines = parseDefines(output.stdout());
            if (defines.isEmpty()) {
                LOG.warn("No macros from " + command + ": " + output.stderr());
                return null;
            }
            return new CCompilerInfo(kind, defines, parseSearchList(output.stderr()), versionOf(defines, cpp));
        }
        catch (IOException e) {
            LOG.warn(e);
            return null;
        }
        finally {
            deleteQuietly(input);
        }
    }

    private static @Nullable CCompilerInfo collectMsvc(Path compiler,
                                                       CCompilerSwitches switches,
                                                       boolean cpp,
                                                       @Nullable Path workingDirectory,
                                                       Map<String, String> environment) {
        Path input = null;
        try {
            input = Files.createTempFile("consulo-cpp-probe", cpp ? ".cpp" : ".c");
            List<String> command = new ArrayList<>();
            command.add(compiler.toString());
            command.add("/nologo");
            command.addAll(switches.probeSwitches());
            command.addAll(List.of(cpp ? "/TP" : "/TC", "/Zc:preprocessor", "/PD", "/EP", input.toString()));
            Output output = run(command, workingDirectory, environment);
            if (output == null) {
                return null;
            }
            Map<String, String> defines = parseDefines(output.stdout());
            List<String> includePaths = new ArrayList<>();
            String include = environment.containsKey("INCLUDE") ? environment.get("INCLUDE") : System.getenv("INCLUDE");
            if (include != null) {
                for (String path : include.split(";")) {
                    if (!path.isBlank()) {
                        includePaths.add(path.trim());
                    }
                }
            }
            return new CCompilerInfo(CCompilerKind.MSVC, defines, includePaths, versionOf(defines, cpp));
        }
        catch (IOException e) {
            LOG.warn(e);
            return null;
        }
        finally {
            deleteQuietly(input);
        }
    }

    /**
     * The object-like macros of {@code #define NAME VALUE} lines; function-like ones keep their parameters in the
     * name, as the module's defines have them.
     */
    static Map<String, String> parseDefines(String text) {
        Map<String, String> defines = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("#define ")) {
                continue;
            }
            String rest = trimmed.substring("#define ".length()).trim();
            int end = 0;
            while (end < rest.length() && (Character.isJavaIdentifierPart(rest.charAt(end)))) {
                end++;
            }
            if (end == 0) {
                continue;
            }
            if (end < rest.length() && rest.charAt(end) == '(') {
                int close = rest.indexOf(')', end);
                if (close < 0) {
                    continue;
                }
                end = close + 1;
            }
            defines.put(rest.substring(0, end), rest.substring(end).trim());
        }
        return defines;
    }

    /**
     * The directories of {@code #include <...> search starts here:} the {@code -v} of gcc and clang prints; the
     * framework directories of Apple's are not header directories.
     */
    static List<String> parseSearchList(String text) {
        List<String> paths = new ArrayList<>();
        boolean inList = false;
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#include <...> search starts here:")) {
                inList = true;
            }
            else if (trimmed.startsWith("End of search list.")) {
                break;
            }
            else if (inList && !trimmed.isEmpty() && !trimmed.endsWith("(framework directory)")) {
                paths.add(Path.of(trimmed).normalize().toString());
            }
        }
        return paths;
    }

    static @Nullable String versionOf(Map<String, String> defines, boolean cpp) {
        if (cpp) {
            String value = defines.containsKey("_MSVC_LANG") ? defines.get("_MSVC_LANG") : defines.get("__cplusplus");
            long year = yearOf(value);
            if (year < 0) {
                return null;
            }
            if (year > 202002) {
                return Cpp23LanguageVersion.ID;
            }
            if (year > 201703) {
                return Cpp20LanguageVersion.ID;
            }
            if (year > 201402) {
                return Cpp17LanguageVersion.ID;
            }
            if (year > 201103) {
                return Cpp14LanguageVersion.ID;
            }
            return year > 199711 ? Cpp11LanguageVersion.ID : Cpp98LanguageVersion.ID;
        }
        long year = yearOf(defines.get("__STDC_VERSION__"));
        if (year < 0) {
            return defines.containsKey("__STDC__") ? C89LanguageVersion.ID : null;
        }
        if (year > 201710) {
            return C23LanguageVersion.ID;
        }
        if (year > 201112) {
            return C17LanguageVersion.ID;
        }
        if (year > 199901) {
            return C11LanguageVersion.ID;
        }
        return year >= 199901 ? C99LanguageVersion.ID : C89LanguageVersion.ID;
    }

    private static long yearOf(@Nullable String value) {
        if (value == null) {
            return -1;
        }
        String digits = value.trim();
        while (!digits.isEmpty() && !Character.isDigit(digits.charAt(digits.length() - 1))) {
            digits = digits.substring(0, digits.length() - 1);
        }
        try {
            return Long.parseLong(digits);
        }
        catch (NumberFormatException e) {
            return -1;
        }
    }

    private record Output(int exitCode, String stdout, String stderr) {
    }

    private static @Nullable Output run(List<String> command, @Nullable Path workingDirectory, Map<String, String> environment) {
        File stdout = null;
        File stderr = null;
        try {
            stdout = File.createTempFile("consulo-cpp-probe", ".out");
            stderr = File.createTempFile("consulo-cpp-probe", ".err");
            ProcessBuilder builder = new ProcessBuilder(command)
                .redirectInput(ProcessBuilder.Redirect.from(new File(System.getProperty("os.name").startsWith("Windows") ? "NUL" : "/dev/null")))
                .redirectOutput(stdout)
                .redirectError(stderr);
            if (workingDirectory != null) {
                builder.directory(workingDirectory.toFile());
            }
            builder.environment().putAll(environment);
            Process process = builder.start();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                LOG.warn("Timed out: " + command);
                return null;
            }
            return new Output(process.exitValue(), Files.readString(stdout.toPath(), StandardCharsets.UTF_8),
                Files.readString(stderr.toPath(), StandardCharsets.UTF_8));
        }
        catch (IOException e) {
            LOG.warn("Cannot run " + command, e);
            return null;
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        finally {
            deleteQuietly(stdout == null ? null : stdout.toPath());
            deleteQuietly(stderr == null ? null : stderr.toPath());
        }
    }

    private static void deleteQuietly(@Nullable Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            }
            catch (IOException ignored) {
                // a temporary file
            }
        }
    }
}
