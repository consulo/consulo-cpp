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

/**
 * The family of a C/C++ compiler: what its switches are spelled like and how it tells what it predefines.
 *
 * @author VISTALL
 * @since 2026-11-28
 */
public enum CCompilerKind {
    GCC(false),
    CLANG(false),
    APPLE_CLANG(false),
    MSVC(true),
    /**
     * clang with the switches of MSVC.
     */
    CLANG_CL(true),
    UNKNOWN(false);

    private final boolean myMsvcSwitches;

    CCompilerKind(boolean msvcSwitches) {
        myMsvcSwitches = msvcSwitches;
    }

    /**
     * Whether its switches are spelled as MSVC's - {@code /D}, {@code /FI}, {@code /std:c++20}.
     */
    public boolean hasMsvcSwitches() {
        return myMsvcSwitches;
    }

    public boolean isClang() {
        return this == CLANG || this == APPLE_CLANG || this == CLANG_CL;
    }
}
