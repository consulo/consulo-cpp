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
import consulo.cpp.lang.version.C89LanguageVersion;
import consulo.cpp.lang.version.C99LanguageVersion;
import consulo.cpp.lang.version.Cpp11LanguageVersion;
import consulo.cpp.lang.version.Cpp14LanguageVersion;
import consulo.cpp.lang.version.Cpp17LanguageVersion;
import consulo.cpp.lang.version.Cpp20LanguageVersion;
import consulo.cpp.lang.version.Cpp23LanguageVersion;
import consulo.cpp.moduleAware.CFileOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Parsing compiler switches, and what gcc and clang - when installed - tell they predefine.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public class CCompilerTest {
    @Test
    public void testGnuSwitches() {
        CCompilerSwitches switches = CCompilerSwitches.parse(CCompilerKind.GCC, List.of(
            "-c", "src/a.cc", "-o", "out/a.o", "-DA", "-D", "B=2", "-DC=x", "-UC", "-UD", "-Iinc", "-I", "inc2", "-iquote", "q",
            "-isystem", "/sys", "-idirafter", "/after", "-include", "pre.h", "-include-pch", "pch.h.pch", "-std=gnu++2a",
            "--sysroot=/root", "-MD", "-MF", "a.d", "-O2", "-fno-exceptions", "-x", "c++"
        ));
        assertEquals(Map.of("A", "1", "B", "2"), switches.defines());
        assertEquals(List.of("C", "D"), switches.undefines());
        assertEquals(List.of("inc", "inc2"), switches.includePaths());
        assertEquals(List.of("q"), switches.quoteIncludePaths());
        assertEquals(List.of("/sys"), switches.systemIncludePaths());
        assertEquals(List.of("/after"), switches.afterIncludePaths());
        assertEquals(List.of("pre.h"), switches.forcedIncludes());
        assertEquals("gnu++2a", switches.standard());
        assertEquals("/root", switches.sysroot());
        assertEquals("c++", switches.language());
        assertTrue(switches.probeSwitches().contains("-O2"));
        assertTrue(switches.probeSwitches().contains("-fno-exceptions"));
        assertTrue(switches.probeSwitches().contains("-std=gnu++2a"));
        assertFalse(switches.probeSwitches().contains("src/a.cc"));
        assertFalse(switches.probeSwitches().contains("out/a.o"));
        assertFalse(switches.probeSwitches().contains("pre.h"));
        assertFalse(switches.probeSwitches().contains("a.d"));

        CFileOptions options = switches.toFileOptions();
        assertEquals(List.of("q", "inc", "inc2", "/sys", "/after"), options.includePaths());
        assertEquals(Cpp20LanguageVersion.ID, options.cppStandard());
        assertNull(options.cStandard());
        assertEquals("/root", options.sysroot());
    }

    @Test
    public void testMsvcSwitches() {
        CCompilerSwitches switches = CCompilerSwitches.parse(CCompilerKind.MSVC, List.of(
            "/c", "a.cpp", "/Foout\\a.obj", "/DWIN32", "-D", "UNICODE", "/D_X=3", "/UNDEBUG", "/Iinc", "/I", "C:\\inc2",
            "/external:I", "C:\\sys", "/FIpre.h", "/std:c++latest", "/EHsc", "/TP"
        ));
        assertEquals(Map.of("WIN32", "1", "UNICODE", "1", "_X", "3"), switches.defines());
        assertEquals(List.of("NDEBUG"), switches.undefines());
        assertEquals(List.of("inc", "C:\\inc2"), switches.includePaths());
        assertEquals(List.of("C:\\sys"), switches.systemIncludePaths());
        assertEquals(List.of("pre.h"), switches.forcedIncludes());
        assertEquals("c++latest", switches.standard());
        assertEquals("c++", switches.language());
        assertTrue(switches.probeSwitches().contains("/EHsc"));
        assertFalse(switches.probeSwitches().contains("a.cpp"));
        assertFalse(switches.probeSwitches().contains("/Foout\\a.obj"));
        assertEquals(Cpp23LanguageVersion.ID, switches.toFileOptions().cppStandard());
    }

    @Test
    public void testResponseFile(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("a.rsp"), "-I \"dir with space\"\n-DQ=\\\"text\\\" @b.rsp\n");
        Files.writeString(directory.resolve("b.rsp"), "-std=c11");
        CCompilerSwitches switches = CCompilerSwitches.parse(CCompilerKind.CLANG, List.of("@a.rsp"), directory);
        assertEquals(List.of(directory.resolve("dir with space").toString()), switches.includePaths());
        assertEquals("\"text\"", switches.defines().get("Q"));
        assertEquals(C11LanguageVersion.ID, switches.toFileOptions().cStandard());
    }

    @Test
    public void testRelativePathsAndTarget(@TempDir Path directory) {
        CCompilerSwitches switches = CCompilerSwitches.parse(CCompilerKind.CLANG, List.of(
            "-target", "x86_64-unknown-linux-gnu", "-isystem\"../sdk/include\"".replace("\"", ""), "-I", ".", "--sysroot=../sdk",
            "-include-pch", "pch.h.gch", "-include", "Definitions.h", "src.cpp"
        ), directory);
        assertEquals(List.of("-target", "x86_64-unknown-linux-gnu", "-isystem", "../sdk/include", "-I", ".", "--sysroot=../sdk"), switches.probeSwitches());
        assertEquals(List.of(directory.getParent().resolve("sdk/include").toString()), switches.systemIncludePaths());
        assertEquals(List.of(directory.toString()), switches.includePaths());
        assertEquals(directory.getParent().resolve("sdk").toString(), switches.sysroot());
        assertEquals(List.of(directory.resolve("Definitions.h").toString()), switches.forcedIncludes());
    }

    @Test
    public void testStandards() {
        assertEquals(Cpp11LanguageVersion.ID, CCompilerSwitches.languageVersionIdOf("c++0x"));
        assertEquals(Cpp14LanguageVersion.ID, CCompilerSwitches.languageVersionIdOf("gnu++1y"));
        assertEquals(Cpp17LanguageVersion.ID, CCompilerSwitches.languageVersionIdOf("c++17"));
        assertEquals(Cpp23LanguageVersion.ID, CCompilerSwitches.languageVersionIdOf("c++2c"));
        assertEquals(C89LanguageVersion.ID, CCompilerSwitches.languageVersionIdOf("ansi"));
        assertEquals(C99LanguageVersion.ID, CCompilerSwitches.languageVersionIdOf("iso9899:1999"));
        assertEquals(C17LanguageVersion.ID, CCompilerSwitches.languageVersionIdOf("gnu18"));
        assertNull(CCompilerSwitches.languageVersionIdOf("c++99"));
    }

    @Test
    public void testSysrootedIncludes() {
        CFileOptions options = new CFileOptions(Map.of(), List.of("=/usr/include", "$SYSROOT/opt", "/abs"), List.of(), null, null, "/root");
        assertEquals(List.of("/root/usr/include", "/root/opt", "/abs"), options.includePaths());
    }

    @Test
    public void testGcc() {
        probe(Path.of("/usr/bin/g++"), CCompilerKind.GCC);
    }

    @Test
    public void testClang() {
        probe(Path.of("/usr/bin/clang++"), CCompilerKind.CLANG);
    }

    private static void probe(Path compiler, CCompilerKind expectedKind) {
        assumeTrue(Files.isExecutable(compiler), compiler + " is not installed");
        CCompilerKind kind = CCompilerInfo.detectKind(compiler, Map.of());
        assertEquals(expectedKind, kind);

        CCompilerSwitches switches = CCompilerSwitches.parse(kind, List.of("-std=c++17", "-DMINE=7", "-c", "a.cpp"));
        CCompilerInfo info = CCompilerInfo.collect(compiler, kind, switches, true, null, Map.of());
        assertNotNull(info);
        assertEquals(Cpp17LanguageVersion.ID, info.languageVersionId());
        assertEquals("7", info.defines().get("MINE"));
        assertTrue(info.defines().containsKey("__x86_64__") || info.defines().containsKey("__aarch64__"));
        assertFalse(info.includePaths().isEmpty());
        assertTrue(info.includePaths().stream().anyMatch(path -> path.endsWith("include")));
        assertTrue(CCompilerInfo.collect(compiler, kind, switches, true, null, Map.of()) == info, "kept for the same switches");

        CCompilerInfo c = CCompilerInfo.collect(compiler, kind, CCompilerSwitches.parse(kind, List.of("-x", "c", "-std=c99")), true, null, Map.of());
        assertNotNull(c);
        assertEquals(C99LanguageVersion.ID, c.languageVersionId());

        CFileOptions options = info.toFileOptions(CCompilerSwitches.parse(kind, List.of("-Iown", "-U__GNUC__", "-std=c++20")));
        assertEquals("own", options.includePaths().get(0));
        assertFalse(options.defines().containsKey("__GNUC__"));
        assertEquals(Cpp20LanguageVersion.ID, options.cppStandard());
    }
}
