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

import consulo.util.dataholder.Key;
import consulo.util.io.FileUtil;
import consulo.component.ProcessCanceledException;
import consulo.util.io.URLUtil;
import consulo.virtualFileSystem.LocalFileSystem;
import consulo.virtualFileSystem.VirtualFileManager;
import consulo.virtualFileSystem.VirtualFile;
import consulo.virtualFileSystem.VirtualFileManager;
import consulo.virtualFileSystem.util.VirtualFileUtil;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Collects the files a C/C++ file pulls in transitively, and reduces them to a fingerprint.
 * <p>
 * The fingerprint is what makes a header edit reach the files that include it: it is part of the option the
 * module-aware index records, so when a header changes the includer's option changes and it is re-indexed.
 * <p>
 * The walk reads text rather than PSI or stubs on purpose - it runs while the index is being built, where
 * loading PSI for every header would be both slow and re-entrant.
 */
public final class CIncludeWalker {
    private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s*[\"<]([^\">]+)[\">]");

    /** A guard against pathological include graphs; the fingerprint stays stable, it just stops widening. */
    private static final int MAX_FILES = 256;

    private record DirectIncludes(long stamp, List<String> names) {
    }

    private static final Key<DirectIncludes> DIRECT_INCLUDES = Key.create("CIncludeWalker.directIncludes");

    private record ResolvedIncludes(long stamp, long structureStamp, int computedCount, List<VirtualFile> roots, List<VirtualFile> files) {
    }

    private static final Key<ResolvedIncludes> RESOLVED_INCLUDES = Key.create("CIncludeWalker.resolvedIncludes");

    /**
     * The names {@code #include MACRO(args)} of a file came to while it was expanded, for this content of it: the text of
     * the file does not tell them.
     */
    private record ComputedIncludes(long stamp, Set<String> names) {
    }

    private static final Key<ComputedIncludes> COMPUTED_INCLUDES = Key.create("CIncludeWalker.computedIncludes");

    /**
     * Records that a computed include of {@code file} named {@code name} - what the expander made of its macros.
     */
    public static void noteComputedInclude(VirtualFile file, String name) {
        long stamp = file.getModificationStamp();
        while (true) {
            ComputedIncludes known = file.getUserData(COMPUTED_INCLUDES);
            if (known != null && known.stamp() == stamp && known.names().contains(name)) {
                return;
            }
            Set<String> names = new java.util.LinkedHashSet<>(known != null && known.stamp() == stamp ? known.names() : Set.of());
            names.add(name);
            ComputedIncludes updated = new ComputedIncludes(stamp, Set.copyOf(names));
            if (((consulo.util.dataholder.UserDataHolderEx) file).replace(COMPUTED_INCLUDES, known, updated)) {
                return;
            }
        }
    }

    private static Set<String> computedIncludesOf(VirtualFile file) {
        ComputedIncludes known = file.getUserData(COMPUTED_INCLUDES);
        return known == null || known.stamp() != file.getModificationStamp() ? Set.of() : known.names();
    }

    private CIncludeWalker() {
    }

    /**
     * @return the files {@code start} includes transitively, not including {@code start} itself
     */
    public static Set<VirtualFile> walk(VirtualFile start, List<VirtualFile> includeRoots) {
        Set<VirtualFile> visited = new LinkedHashSet<>();
        collect(start, includeRoots, visited);
        visited.remove(start);
        return visited;
    }

    public static String fingerprintFor(VirtualFile start, List<VirtualFile> includeRoots) {
        return fingerprint(walk(start, includeRoots));
    }

    /**
     * The fingerprint of what {@code start} pulls in with the headers forced in before its first line, so editing one
     * of those re-indexes every file of the module too.
     */
    public static String fingerprintFor(VirtualFile start, List<String> forcedIncludes, List<VirtualFile> includeRoots) {
        Set<VirtualFile> visited = new LinkedHashSet<>();
        collect(start, includeRoots, visited);
        for (String forcedInclude : forcedIncludes) {
            collect(resolveForcedInclude(forcedInclude, start, includeRoots), includeRoots, visited);
        }
        visited.remove(start);
        return fingerprint(visited);
    }

    /**
     * A forced include of {@code from}: an absolute path, or a name looked up as an {@code #include "name"} on its first
     * line would be.
     */
    public static @Nullable VirtualFile resolveForcedInclude(String path, VirtualFile from, List<VirtualFile> includeRoots) {
        if (isUrl(path) || FileUtil.isAbsolute(path)) {
            VirtualFile file = findFile(path);
            return file == null || file.isDirectory() ? null : file;
        }
        return resolve(path, from, includeRoots);
    }

    /**
     * The file or directory an include path or a forced include names: a local path, or the URL of any file system -
     * {@code zip://.../plugin.jar!/include} for the headers a dialect's plugin bundles. The platform has no {@code jar}
     * file system: a {@code jar:} URL of a class loader resource is converted with
     * {@code VirtualFileUtil.convertFromUrl(url, VirtualFileManager.getInstance())}.
     */
    public static @Nullable VirtualFile findFile(String pathOrUrl) {
        if (isUrl(pathOrUrl)) {
            return VirtualFileManager.getInstance().findFileByUrl(pathOrUrl);
        }
        return LocalFileSystem.getInstance().findFileByPath(pathOrUrl);
    }

    private static boolean isUrl(String path) {
        return path.contains(URLUtil.SCHEME_SEPARATOR);
    }

    /**
     * Folds the identity and current state of every included file into one value, so any edit to any of them
     * produces a different fingerprint.
     */
    public static String fingerprint(Collection<VirtualFile> files) {
        if (files.isEmpty()) {
            return "";
        }

        List<String> parts = new ArrayList<>(files.size());
        for (VirtualFile file : files) {
            parts.add(file.getPath() + ':' + file.getTimeStamp() + ':' + file.getLength());
        }
        Collections.sort(parts);

        long hash = 0xcbf29ce484222325L;
        for (String part : parts) {
            for (int i = 0; i < part.length(); i++) {
                hash ^= part.charAt(i);
                hash *= 0x100000001b3L;
            }
            hash ^= '\n';
            hash *= 0x100000001b3L;
        }
        return Long.toHexString(hash);
    }

    private static void collect(@Nullable VirtualFile file, List<VirtualFile> includeRoots, Set<VirtualFile> visited) {
        if (file == null || file.isDirectory() || visited.size() >= MAX_FILES || !visited.add(file)) {
            return;
        }

        for (VirtualFile included : resolvedIncludesOf(file, includeRoots)) {
            collect(included, includeRoots, visited);
        }
    }

    /**
     * The files a file includes directly, resolved once per modification of the file, of the file system's structure
     * and of the include directories: resolving a name probes every include directory, and boost has more than a
     * hundred of them.
     */
    public static List<VirtualFile> resolvedIncludesOf(VirtualFile file, List<VirtualFile> includeRoots) {
        long stamp = file.getModificationStamp();
        long structureStamp = VirtualFileManager.getInstance().getStructureModificationCount();
        Set<String> computed = computedIncludesOf(file);
        ResolvedIncludes cached = file.getUserData(RESOLVED_INCLUDES);
        if (cached != null && cached.stamp() == stamp && cached.structureStamp() == structureStamp && cached.computedCount() == computed.size()
            && cached.roots().equals(includeRoots)) {
            return cached.files();
        }

        List<String> names = new ArrayList<>(directIncludesOf(file));
        names.addAll(computed);
        List<VirtualFile> files = new ArrayList<>();
        for (String includeName : names) {
            VirtualFile included = resolve(includeName, file, includeRoots);
            if (included != null) {
                files.add(included);
            }
        }
        List<VirtualFile> result = List.copyOf(files);
        file.putUserData(RESOLVED_INCLUDES, new ResolvedIncludes(stamp, structureStamp, computed.size(), List.copyOf(includeRoots), result));
        return result;
    }

    /**
     * The names a file includes directly, read once per modification of the file: every file including a header walks
     * through it, and a header of a project like boost is reached from thousands of files.
     */
    private static List<String> directIncludesOf(VirtualFile file) {
        long stamp = file.getModificationStamp();
        DirectIncludes cached = file.getUserData(DIRECT_INCLUDES);
        if (cached != null && cached.stamp() == stamp) {
            return cached.names();
        }

        String text;
        try {
            text = VirtualFileUtil.loadText(file);
        }
        catch (ProcessCanceledException canceled) {
            // a canceled read is no unreadable file: remembering it would leave the file without includes
            throw canceled;
        }
        catch (IOException | RuntimeException unreadable) {
            return List.of();
        }

        List<String> names = new ArrayList<>();
        for (String line : text.split("\n")) {
            Matcher matcher = INCLUDE.matcher(line);
            if (matcher.find()) {
                names.add(matcher.group(1));
            }
        }
        List<String> result = List.copyOf(names);
        file.putUserData(DIRECT_INCLUDES, new DirectIncludes(stamp, result));
        return result;
    }

    private static @Nullable VirtualFile resolve(String includeName, VirtualFile from, List<VirtualFile> includeRoots) {
        VirtualFile parent = from.getParent();
        if (parent != null) {
            VirtualFile found = parent.findFileByRelativePath(includeName);
            if (found != null && !found.isDirectory()) {
                return found;
            }
        }
        for (VirtualFile root : includeRoots) {
            VirtualFile found = root.findFileByRelativePath(includeName);
            if (found != null && !found.isDirectory()) {
                return found;
            }
        }
        return null;
    }
}
