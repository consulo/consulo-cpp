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
package consulo.cpp.moduleAware;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Options a {@link CFileOptionsContributor} adds to a file: its {@code defines} override those of the module, its
 * {@code includePaths} are searched after the module's, and its {@code forcedIncludes} come before the module's - nvcc
 * includes {@code cuda_runtime.h} before anything a user forces.
 *
 * @param cppStandard the id of the C++ language version the file is parsed with when its module configures none
 * @param cStandard   the id of the C language version the file is parsed with when its module configures none
 * @param sysroot     the {@code --sysroot}: an include directory starting with {@code =} or {@code $SYSROOT} is under it
 * @author VISTALL
 * @since 2026-11-13
 */
public record CFileOptions(Map<String, String> defines,
                           List<String> includePaths,
                           List<String> forcedIncludes,
                           @Nullable String cppStandard,
                           @Nullable String cStandard,
                           @Nullable String sysroot) {
    public CFileOptions {
        defines = Map.copyOf(defines);
        includePaths = List.copyOf(sysrooted(includePaths, sysroot));
        forcedIncludes = List.copyOf(forcedIncludes);
    }

    public CFileOptions(Map<String, String> defines, List<String> includePaths, List<String> forcedIncludes, @Nullable String cppStandard) {
        this(defines, includePaths, forcedIncludes, cppStandard, null, null);
    }

    private static List<String> sysrooted(List<String> includePaths, @Nullable String sysroot) {
        if (sysroot == null || sysroot.isEmpty()) {
            return includePaths;
        }
        List<String> result = new ArrayList<>(includePaths.size());
        for (String path : includePaths) {
            if (path.startsWith("=")) {
                result.add(sysroot + path.substring(1));
            }
            else if (path.startsWith("$SYSROOT")) {
                result.add(sysroot + path.substring("$SYSROOT".length()));
            }
            else {
                result.add(path);
            }
        }
        return result;
    }
}
