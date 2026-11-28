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
import org.jspecify.annotations.Nullable;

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

/**
 * What the switches of a compile tell of how a file is preprocessed: the macros defined and undefined, the include
 * directories, the headers included before the first line, the standard and the sysroot. The switches are of GNU
 * spelling - gcc, clang - or of MSVC's - cl, clang-cl - as the {@link CCompilerKind} has them; {@code @file} response
 * files are read. With the working directory of the compile given, the relative paths of the switches are resolved
 * against it.
 *
 * @param defines            the {@code -D} macros in order, a later one replacing an earlier; a {@code -U} after one removes it
 * @param undefines          the {@code -U} macros not defined again after
 * @param quoteIncludePaths  {@code -iquote}: searched for {@code #include "..."} only
 * @param includePaths       {@code -I}, {@code /I}
 * @param systemIncludePaths {@code -isystem}, {@code /external:I}, {@code /imsvc}
 * @param afterIncludePaths  {@code -idirafter}: searched after the system directories
 * @param forcedIncludes     {@code -include}, {@code /FI}
 * @param standard           the standard as spelled - {@code gnu++20}, {@code c++latest} - or null when not given
 * @param sysroot            {@code --sysroot}, {@code -isysroot}
 * @param language           {@code c} or {@code c++} when {@code -x} or {@code /TC} / {@code /TP} gives it
 * @param probeSwitches      the switches which change what the compiler predefines, for {@link CCompilerInfo} to run it with:
 *                           all but the inputs, outputs, dependency files and forced includes
 * @author VISTALL
 * @since 2026-11-28
 */
public record CCompilerSwitches(Map<String, String> defines,
                                List<String> undefines,
                                List<String> quoteIncludePaths,
                                List<String> includePaths,
                                List<String> systemIncludePaths,
                                List<String> afterIncludePaths,
                                List<String> forcedIncludes,
                                @Nullable String standard,
                                @Nullable String sysroot,
                                @Nullable String language,
                                List<String> probeSwitches) {
    public CCompilerSwitches {
        defines = Collections.unmodifiableMap(new LinkedHashMap<>(defines));
        undefines = List.copyOf(undefines);
        quoteIncludePaths = List.copyOf(quoteIncludePaths);
        includePaths = List.copyOf(includePaths);
        systemIncludePaths = List.copyOf(systemIncludePaths);
        afterIncludePaths = List.copyOf(afterIncludePaths);
        forcedIncludes = List.copyOf(forcedIncludes);
        probeSwitches = List.copyOf(probeSwitches);
    }

    /**
     * Switches of GNU spelling taking their value as the next argument, or glued - {@code -Ipath}.
     */
    private static final List<String> GNU_WITH_VALUE = List.of(
        "-D", "-U", "-I", "-iquote", "-isystem", "-idirafter", "-include", "-imacros", "-isysroot", "-x", "-o", "-MF", "-MT", "-MQ"
    );

    /**
     * Other switches taking the next argument as their value: kept with it for the probe, but for {@code -include-pch}.
     */
    private static final List<String> GNU_OTHER_WITH_VALUE = List.of(
        "-target", "-arch", "-Xclang", "-Xpreprocessor", "-mllvm", "-iprefix", "-iwithprefix", "-iwithprefixbefore", "-imultilib",
        "-include-pch", "-Xlinker", "-Xassembler", "-MJ", "-gcc-toolchain", "--gcc-toolchain", "--target", "-F"
    );

    /**
     * Those of {@link #GNU_WITH_VALUE} which take their value glued too.
     */
    private static final List<String> GLUED = List.of(
        "-D", "-U", "-I", "-iquote", "-isystem", "-idirafter", "-isysroot", "-x", "-o", "-MF", "-MT", "-MQ"
    );

    /**
     * Switches whose value is a file the compile reads or writes, not one which changes what it predefines.
     */
    private static final List<String> NOT_FOR_PROBE = List.of("-o", "-MF", "-MT", "-MQ", "-include", "-imacros");

    public static CCompilerSwitches parse(CCompilerKind kind, List<String> arguments) {
        return parse(kind, arguments, null);
    }

    /**
     * @param workingDirectory what a relative {@code @file} is relative to; null when they are not read
     */
    public static CCompilerSwitches parse(CCompilerKind kind, List<String> arguments, @Nullable Path workingDirectory) {
        Parser parser = new Parser(workingDirectory);
        List<String> expanded = expandResponseFiles(arguments, workingDirectory, 0);
        if (kind.hasMsvcSwitches()) {
            parser.parseMsvc(expanded);
        }
        else {
            parser.parseGnu(expanded);
        }
        return parser.build();
    }

    /**
     * The id of the language version a standard as the compiler spells it is - {@code gnu++2a}, {@code c11},
     * {@code c++latest} - or null when unknown.
     */
    public static @Nullable String languageVersionIdOf(@Nullable String standard) {
        if (standard == null) {
            return null;
        }
        String value = standard.toLowerCase(Locale.ROOT);
        if (value.startsWith("iso9899:")) {
            value = "c" + value.substring("iso9899:".length());
        }
        int plus = value.lastIndexOf("++");
        if (plus >= 0) {
            String year = value.substring(plus + 2);
            return switch (year) {
                case "98", "03" -> Cpp98LanguageVersion.ID;
                case "11", "0x" -> Cpp11LanguageVersion.ID;
                case "14", "1y" -> Cpp14LanguageVersion.ID;
                case "17", "1z" -> Cpp17LanguageVersion.ID;
                case "20", "2a" -> Cpp20LanguageVersion.ID;
                case "23", "2b", "26", "2c", "latest" -> Cpp23LanguageVersion.ID;
                default -> null;
            };
        }
        if (value.equals("ansi")) {
            return C89LanguageVersion.ID;
        }
        String year = value.startsWith("gnu") ? value.substring(3) : value.startsWith("c") ? value.substring(1) : value;
        return switch (year) {
            case "89", "90", "1990" -> C89LanguageVersion.ID;
            case "99", "9x", "1999", "199409" -> C99LanguageVersion.ID;
            case "11", "1x", "2011" -> C11LanguageVersion.ID;
            case "17", "18", "2017", "2018" -> C17LanguageVersion.ID;
            case "23", "2x", "2y", "latest" -> C23LanguageVersion.ID;
            default -> null;
        };
    }

    /**
     * The options consulo-cpp preprocesses a file with: the include directories in the order the compiler searches a
     * {@code #include "..."}, the standard as the C or the C++ one it is.
     */
    public CFileOptions toFileOptions() {
        List<String> paths = new ArrayList<>(quoteIncludePaths);
        paths.addAll(includePaths);
        paths.addAll(systemIncludePaths);
        paths.addAll(afterIncludePaths);
        String versionId = languageVersionIdOf(standard);
        boolean cpp = standard != null && standard.contains("++");
        return new CFileOptions(defines, paths, forcedIncludes, cpp ? versionId : null, cpp ? null : versionId, sysroot);
    }

    private static List<String> expandResponseFiles(List<String> arguments, @Nullable Path workingDirectory, int depth) {
        List<String> result = new ArrayList<>(arguments.size());
        for (String argument : arguments) {
            if (argument.length() > 1 && argument.startsWith("@") && workingDirectory != null && depth < 8) {
                Path file = workingDirectory.resolve(argument.substring(1));
                if (Files.isRegularFile(file)) {
                    try {
                        String text = Files.readString(file, StandardCharsets.UTF_8);
                        result.addAll(expandResponseFiles(tokenize(text), workingDirectory, depth + 1));
                        continue;
                    }
                    catch (IOException ignored) {
                        // kept as it is, as the compiler would fail on it
                    }
                }
            }
            result.add(argument);
        }
        return result;
    }

    /**
     * Splits a response file into arguments: by white space, double quotes keeping it, a backslash escaping a quote.
     */
    static List<String> tokenize(CharSequence text) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length() && (text.charAt(i + 1) == '"' || text.charAt(i + 1) == '\\')) {
                current.append(text.charAt(++i));
                any = true;
            }
            else if (c == '"') {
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

    private static final class Parser {
        private final Map<String, String> myDefines = new LinkedHashMap<>();
        private final List<String> myUndefines = new ArrayList<>();
        private final List<String> myQuoteIncludePaths = new ArrayList<>();
        private final List<String> myIncludePaths = new ArrayList<>();
        private final List<String> mySystemIncludePaths = new ArrayList<>();
        private final List<String> myAfterIncludePaths = new ArrayList<>();
        private final List<String> myForcedIncludes = new ArrayList<>();
        private final List<String> myProbeSwitches = new ArrayList<>();
        private @Nullable String myStandard;
        private @Nullable String mySysroot;
        private @Nullable String myLanguage;
        private final @Nullable Path myWorkingDirectory;

        Parser(@Nullable Path workingDirectory) {
            myWorkingDirectory = workingDirectory;
        }

        /**
         * A path of the switches as the compile reads it: a relative one is relative to where it runs.
         */
        private String path(String value) {
            if (myWorkingDirectory == null || value.isEmpty() || value.startsWith("=") || value.startsWith("$SYSROOT")) {
                return value;
            }
            try {
                Path path = Path.of(value);
                return path.isAbsolute() ? value : myWorkingDirectory.resolve(path).normalize().toString();
            }
            catch (RuntimeException e) {
                return value;
            }
        }

        void parseGnu(List<String> arguments) {
            for (int i = 0; i < arguments.size(); i++) {
                String argument = arguments.get(i);
                String name = null;
                String value = null;
                for (String option : GNU_WITH_VALUE) {
                    if (argument.equals(option)) {
                        name = option;
                        value = i + 1 < arguments.size() ? arguments.get(++i) : "";
                        break;
                    }
                    // glued: -Ipath, -iquotepath; but -include-pch is not an -include
                    if (argument.startsWith(option) && GLUED.contains(option)) {
                        name = option;
                        value = argument.substring(option.length());
                        break;
                    }
                }
                if (name == null) {
                    if (argument.startsWith("-std=") || argument.startsWith("--std=")) {
                        myStandard = argument.substring(argument.indexOf('=') + 1);
                    }
                    else if (argument.equals("--std") && i + 1 < arguments.size()) {
                        myStandard = arguments.get(++i);
                        myProbeSwitches.add("-std=" + myStandard);
                        continue;
                    }
                    else if (argument.startsWith("--sysroot=")) {
                        mySysroot = path(argument.substring("--sysroot=".length()));
                    }
                    else if (argument.equals("--sysroot") && i + 1 < arguments.size()) {
                        String sysroot = arguments.get(++i);
                        mySysroot = path(sysroot);
                        myProbeSwitches.add("--sysroot=" + sysroot);
                        continue;
                    }
                    if (GNU_OTHER_WITH_VALUE.contains(argument) && i + 1 < arguments.size()) {
                        String next = arguments.get(++i);
                        if (!argument.equals("-include-pch") && !argument.equals("-Xlinker") && !argument.equals("-MJ")) {
                            myProbeSwitches.add(argument);
                            myProbeSwitches.add(next);
                        }
                        continue;
                    }
                    if (isProbeSwitch(argument)) {
                        myProbeSwitches.add(argument);
                    }
                    continue;
                }
                switch (name) {
                    case "-D" -> define(value);
                    case "-U" -> undefine(value);
                    case "-I" -> myIncludePaths.add(path(value));
                    case "-iquote" -> myQuoteIncludePaths.add(path(value));
                    case "-isystem" -> mySystemIncludePaths.add(path(value));
                    case "-idirafter" -> myAfterIncludePaths.add(path(value));
                    case "-include" -> myForcedIncludes.add(path(value));
                    case "-isysroot" -> mySysroot = path(value);
                    case "-x" -> myLanguage = language(value);
                    default -> {
                    }
                }
                if (!NOT_FOR_PROBE.contains(name)) {
                    myProbeSwitches.add(name);
                    myProbeSwitches.add(value);
                }
            }
        }

        void parseMsvc(List<String> arguments) {
            for (int i = 0; i < arguments.size(); i++) {
                String argument = arguments.get(i);
                if (argument.length() < 2 || (argument.charAt(0) != '/' && argument.charAt(0) != '-')) {
                    // an input
                    continue;
                }
                String body = argument.substring(1);
                String value;
                if ((value = valueOf(body, "D", arguments, i)) != null) {
                    i += body.equals("D") ? 1 : 0;
                    define(value);
                    myProbeSwitches.add("/D" + value);
                }
                else if ((value = valueOf(body, "U", arguments, i)) != null) {
                    i += body.equals("U") ? 1 : 0;
                    undefine(value);
                    myProbeSwitches.add("/U" + value);
                }
                else if ((value = valueOf(body, "FI", arguments, i)) != null) {
                    i += body.equals("FI") ? 1 : 0;
                    myForcedIncludes.add(path(value));
                }
                else if ((value = valueOf(body, "external:I", arguments, i)) != null) {
                    i += body.equals("external:I") ? 1 : 0;
                    mySystemIncludePaths.add(path(value));
                }
                else if ((value = valueOf(body, "imsvc", arguments, i)) != null) {
                    i += body.equals("imsvc") ? 1 : 0;
                    mySystemIncludePaths.add(path(value));
                }
                else if ((value = valueOf(body, "I", arguments, i)) != null) {
                    i += body.equals("I") ? 1 : 0;
                    myIncludePaths.add(path(value));
                }
                else if (body.startsWith("std:")) {
                    myStandard = body.substring("std:".length());
                    myProbeSwitches.add(argument);
                }
                else if (body.equals("TP")) {
                    myLanguage = "c++";
                    myProbeSwitches.add(argument);
                }
                else if (body.equals("TC")) {
                    myLanguage = "c";
                    myProbeSwitches.add(argument);
                }
                else if (body.startsWith("Fo") || body.startsWith("Fd") || body.startsWith("Fp") || body.startsWith("Yu") || body.startsWith("Yc")
                    || body.equals("c") || body.startsWith("Tp") || body.startsWith("Tc") || body.startsWith("sourceDependencies")) {
                    // outputs, precompiled headers and inputs
                    if (body.equals("sourceDependencies")) {
                        i++;
                    }
                }
                else {
                    myProbeSwitches.add(argument);
                }
            }
        }

        private static @Nullable String valueOf(String body, String option, List<String> arguments, int index) {
            if (body.equals(option)) {
                return index + 1 < arguments.size() ? arguments.get(index + 1) : "";
            }
            return body.startsWith(option) ? body.substring(option.length()) : null;
        }

        private static boolean isProbeSwitch(String argument) {
            if (!argument.startsWith("-")) {
                // an input
                return false;
            }
            return !argument.equals("-c") && !argument.equals("-S") && !argument.equals("-E") && !argument.startsWith("-M")
                && !argument.startsWith("-include-pch") && !argument.startsWith("-W");
        }

        private static @Nullable String language(String value) {
            return switch (value) {
                case "c", "c-header", "cpp-output" -> "c";
                case "c++", "c++-header", "c++-cpp-output", "objective-c++" -> "c++";
                default -> null;
            };
        }

        private void define(String definition) {
            int equals = definition.indexOf('=');
            String name = equals < 0 ? definition : definition.substring(0, equals);
            myUndefines.remove(name);
            myDefines.remove(name);
            myDefines.put(name, equals < 0 ? "1" : definition.substring(equals + 1));
        }

        private void undefine(String name) {
            myDefines.remove(name);
            if (!myUndefines.contains(name)) {
                myUndefines.add(name);
            }
        }

        CCompilerSwitches build() {
            return new CCompilerSwitches(myDefines, myUndefines, myQuoteIncludePaths, myIncludePaths, mySystemIncludePaths,
                myAfterIncludePaths, myForcedIncludes, myStandard, mySysroot, myLanguage, myProbeSwitches);
        }
    }
}
