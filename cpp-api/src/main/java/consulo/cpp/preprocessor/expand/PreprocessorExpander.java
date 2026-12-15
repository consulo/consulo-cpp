package consulo.cpp.preprocessor.expand;

import consulo.cpp.lang.psi.CPsiTokens;
import consulo.cpp.lang.version.CLanguageVersion;
import consulo.cpp.moduleAware.CIncludeWalker;
import consulo.cpp.preprocessor.CPreprocessorLanguage;
import consulo.cpp.preprocessor.psi.*;
import consulo.cpp.preprocessor.psi.impl.visitor.CPreprocessorRecursiveElementVisitor;
import consulo.document.util.TextRange;
import consulo.language.ast.IElementType;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.util.dataholder.Key;
import consulo.language.psi.stub.IndexingDataKeys;
import consulo.virtualFileSystem.VirtualFile;
import consulo.virtualFileSystem.light.LightVirtualFileBase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author VISTALL
 * @since 17:11/2020-07-31
 */
public class PreprocessorExpander {
    public static final Key<PreprocessorExpander> EXPANDER_KEY = Key.create("PreprocessorExpander");

    /**
     * The macros in scope - of an included file, its includer's own map, which it changes in place: copying thousands
     * of macros for each {@code #include} is most of the cost of expanding a header.
     */
    private final MacroTable myDefines;

    /**
     * The names this expansion - and the includes it expands - defined or undefined, each with what it was before the
     * first change - null for one undefined before: what an includer records of an include.
     */
    private final Map<String, ExpandedMacro> myTouched = new HashMap<>();

    /**
     * A change of a macro by a directive of the file: from {@code offset} on, the macro is {@code macro} - {@code null}
     * once it is undefined. The first change of a name is preceded by one at {@code -1}, what it was before the file.
     */
    private record MacroChange(int offset, @Nullable ExpandedMacro macro) {
    }

    /**
     * The changes of the macros the file's own directives - and the headers it includes - define or undefine, in the
     * order of the file: a macro is what its last change before a use made it, not what it is at the end of the file -
     * {@code #undef __STORAGE__} after the declarations using it does not take it from them.
     */
    private final Map<String, List<MacroChange>> myChanges = new HashMap<>();

    /**
     * The offset of the directive being expanded; {@code -1} outside the file's own directives (forced includes).
     */
    private int myDirectiveOffset = -1;

    private final CTemplateDataModifications myModifications = new CTemplateDataModifications();

    private final CPreprocessorDirectiveCollector rangeCollector = new CPreprocessorDirectiveCollector();

    private final CPreprocessorExpandContext mySourceContext = new SourceContext();

    private final List<TextRange> myInactiveRanges = new ArrayList<>();

    private final PsiFile myPreprocessorFile;
    private final CLanguageVersion myLanguageVersion;
    private final Set<VirtualFile> myProcessedFiles;
    /**
     * Configured include search directories (analogous to {@code -I} flags).
     * Used as a fallback for {@code #include "..."} when the path is not found
     * relative to the current file, and as the primary source for
     * {@code #include <...>}.
     */
    private final List<VirtualFile> myIncludePaths;

    public PreprocessorExpander(PsiFile preprocessorFile, CLanguageVersion languageVersion) {
        this(preprocessorFile, languageVersion, new HashSet<>(), Collections.emptyList(), new LinkedHashMap<>(), List.of());
    }

    public PreprocessorExpander(PsiFile preprocessorFile,
                                CLanguageVersion languageVersion,
                                @NotNull List<VirtualFile> includePaths) {
        this(preprocessorFile, languageVersion, new HashSet<>(), includePaths, new LinkedHashMap<>(), List.of());
    }

    /**
     * Expands with {@code seedDefines} already in scope, as if every name had been defined above the first line.
     * This is how per-module defines and the defines of an including file reach the expansion.
     */
    public PreprocessorExpander(PsiFile preprocessorFile,
                                CLanguageVersion languageVersion,
                                @NotNull List<VirtualFile> includePaths,
                                @NotNull Map<String, String> seedDefines) {
        this(preprocessorFile, languageVersion, includePaths, seedDefines, List.of());
    }

    /**
     * Expands with {@code seedDefines} in scope and then the {@code forcedIncludes} applied, as if each were included
     * above the first line - {@code -include} of gcc and clang, {@code /FI} of MSVC.
     */
    public PreprocessorExpander(PsiFile preprocessorFile,
                                CLanguageVersion languageVersion,
                                @NotNull List<VirtualFile> includePaths,
                                @NotNull Map<String, String> seedDefines,
                                @NotNull List<String> forcedIncludes) {
        this(preprocessorFile, languageVersion, new HashSet<>(), includePaths, seedMacros(languageVersion, seedDefines), forcedIncludes);
    }

    /**
     * @param inheritedMacros the macros in scope above the first line - the macros themselves, so a function-like
     *                        macro an including file defined stays function-like here; the map is the expansion's own,
     *                        changed by its directives
     */
    private PreprocessorExpander(PsiFile preprocessorFile,
                                 CLanguageVersion languageVersion,
                                 Set<VirtualFile> processedFiles,
                                 List<VirtualFile> includePaths,
                                 Map<String, ExpandedMacro> inheritedMacros,
                                 List<String> forcedIncludes) {
        myPreprocessorFile = preprocessorFile;
        myLanguageVersion = languageVersion;
        myProcessedFiles = processedFiles;
        myIncludePaths = includePaths;
        myDefines = inheritedMacros instanceof MacroTable table ? table : new MacroTable(inheritedMacros);

        VirtualFile vFile = sourceFile(preprocessorFile);
        if (vFile != null) {
            myProcessedFiles.add(vFile);
        }

        for (String forcedInclude : forcedIncludes) {
            processForcedInclude(forcedInclude, vFile);
        }

        preprocessorFile.accept(new CPreprocessorRecursiveElementVisitor() {
            @Override
            public void visitElement(PsiElement element) {
                if (element instanceof CPreprocessorDirective directive) {
                    myDirectiveOffset = directive.getTextRange().getStartOffset();
                    directive.expand(mySourceContext);
                }
                else {
                    super.visitElement(element);
                }
            }

            @Override
            public void visitPreprocessorIfBlock(CPreprocessorIfBlock element) {
                TextRange blockRange = element.getTextRange();
                CPsiSharpIfBody activeBody = selectActiveBody(element);

                if (activeBody == null) {
                    myModifications.addOuterRange(blockRange);
                }
                else {
                    TextRange activeRange = activeBody.getTextRange();
                    addOuterRange(blockRange.getStartOffset(), activeRange.getStartOffset());
                    activeBody.acceptChildren(this);
                    addOuterRange(activeRange.getEndOffset(), blockRange.getEndOffset());
                }

                for (PsiElement branch = element.getFirstChild(); branch != null; branch = branch.getNextSibling()) {
                    if (branch instanceof CPsiSharpIfBody && branch != activeBody) {
                        myInactiveRanges.add(branch.getTextRange());
                    }
                }
            }
        });
    }

    // -----------------------------------------------------------------------
    // Include resolution
    // -----------------------------------------------------------------------

    /**
     * The file includes are resolved against: the file itself, or - for a light copy, such as the one completion
     * parses - the file it was copied from, or - for the copy indexing parses - the file it indexes. Without it a
     * {@code #include "Sibling.h"} would not be found next to the file while indexing, and the stubs of the index would
     * not be those of the tree parsed later.
     */
    private static @Nullable VirtualFile sourceFile(PsiFile file) {
        VirtualFile virtualFile = file.getOriginalFile().getVirtualFile();
        if (virtualFile instanceof LightVirtualFileBase light && light.getOriginalFile() != null) {
            return light.getOriginalFile();
        }
        if (virtualFile == null || virtualFile instanceof LightVirtualFileBase) {
            for (PsiFile root : file.getViewProvider().getAllFiles()) {
                VirtualFile indexed = root.getUserData(IndexingDataKeys.VIRTUAL_FILE);
                if (indexed != null) {
                    return indexed;
                }
            }
        }
        return virtualFile;
    }

    /**
     * Resolve a {@code #include "name"} directive.
     * Looks in the current file's directory first; if not found there, falls
     * back to the configured {@link #myIncludePaths}.
     */
    private void processInclude(@Nullable String includeName) {
        if (includeName == null) {
            return;
        }

        VirtualFile currentVFile = sourceFile(myPreprocessorFile);
        if (currentVFile == null) {
            return;
        }

        VirtualFile parent = currentVFile.getParent();
        if (parent != null) {
            // Source 1: file-relative directory
            processIncludeFromDir(includeName, parent);
        }
        else {
            // No parent directory — fall straight through to include search paths
            processIndependInclude(includeName);
        }
    }

    private void processForcedInclude(String path, @Nullable VirtualFile currentVFile) {
        if (currentVFile == null) {
            processIndependInclude(path);
            return;
        }
        VirtualFile found = CIncludeWalker.resolveForcedInclude(path, currentVFile, myIncludePaths);
        if (found != null) {
            processResolvedFile(found);
        }
    }

    /**
     * Resolve a {@code #include <name>} directive (or a {@code #include "name"}
     * that was not found in the file-relative directory).
     * Searches only the configured {@link #myIncludePaths}.
     */
    private void processIndependInclude(@Nullable String includeName) {
        if (includeName == null) {
            return;
        }

        // Source 2: configured include search paths
        for (VirtualFile searchDir : myIncludePaths) {
            VirtualFile found = searchDir.findFileByRelativePath(includeName);
            if (found != null) {
                processResolvedFile(found);
                return;
            }
        }
    }

    /**
     * Resolve {@code includeName} relative to {@code fromDir}.
     * If the file is not found there, falls back to
     * {@link #processIndependInclude} (the configured include paths).
     * <p>
     * Used both for the top-level {@code #include "..."} in the current file
     * and for transitive includes encountered while walking stub trees.
     *
     * @param includeName relative path as written between the quotes / angles
     * @param fromDir     directory from which the path should be resolved first
     */
    private void processIncludeFromDir(@Nullable String includeName, @NotNull VirtualFile fromDir) {
        if (includeName == null) {
            return;
        }

        // Source 1: directory-relative lookup
        VirtualFile found = fromDir.findFileByRelativePath(includeName);
        if (found != null) {
            processResolvedFile(found);
            return;
        }

        // Source 2: fall back to configured include search paths
        processIndependInclude(includeName);
    }

    /**
     * Given a resolved {@link VirtualFile}, perform cycle detection and then
     * read its macro definitions — preferring the stub index to avoid full
     * PSI loading, with a PSI fallback when stubs are not yet available.
     *
     * @param includedVFile the file whose macros should be merged into
     *                      {@link #myDefines}
     */
    private void processResolvedFile(@NotNull VirtualFile includedVFile) {
        // Cycle detection: skip files we are already expanding
        if (!myProcessedFiles.add(includedVFile)) {
            myDefines.noteSkipped(includedVFile);
            return;
        }
        myDefines.noteFile(includedVFile);

        // included before, reading the macros it reads as they are now: it does what it did then
        IncludeEffects known = IncludeEffects.find(includedVFile, myDefines, myProcessedFiles, myIncludePaths, myLanguageVersion);
        if (known != null) {
            replay(known);
            return;
        }
        MacroTable.Recording recording = myDefines.startRecording();
        try {
            expandIncluded(includedVFile);
        }
        finally {
            myDefines.stopRecording(recording);
        }
        IncludeEffects.remember(includedVFile, recording, myDefines, myIncludePaths, myLanguageVersion);
    }

    /**
     * Applies what an include did before: its reads are reads of the include around it, its changes changes of the
     * macros, its files expanded.
     */
    private void replay(IncludeEffects known) {
        for (String name : known.reads()) {
            myDefines.containsKey(name);
        }
        for (VirtualFile file : known.files()) {
            myProcessedFiles.add(file);
            myDefines.noteFile(file);
        }
        for (VirtualFile file : known.skipped()) {
            myDefines.noteSkipped(file);
        }
        for (Map.Entry<String, ExpandedMacro> effect : known.effects().entrySet()) {
            String name = effect.getKey();
            ExpandedMacro before = myDefines.peek(name);
            ExpandedMacro after = effect.getValue();
            if (!myTouched.containsKey(name)) {
                myTouched.put(name, before);
            }
            if (after == null) {
                myDefines.remove(name);
            }
            else {
                myDefines.put(name, after);
            }
            if (before != after) {
                recordChange(name, before, after);
            }
        }
    }

    private void expandIncluded(VirtualFile includedVFile) {

        // the preprocessor tree of the header, never its C tree: parsing that would expand its own includes, and so on
        // through every header it reaches
        PsiFile includedPsiFile = myPreprocessorFile.getManager().findFile(includedVFile);
        if (includedPsiFile == null) {
            return;
        }

        // Only C/C++ files have a CPreprocessorLanguage root — skip everything else
        PsiFile preprocessorRoot = includedPsiFile.getViewProvider().getPsi(CPreprocessorLanguage.INSTANCE);
        if (preprocessorRoot == null) {
            return;
        }

        // Recursively expand the included file, sharing the processed-files set and include paths
        // The child changes our defines in place, so they are the state after the include; what it changed it
        // tells, with what each name was before.
        PreprocessorExpander childExpander =
                new PreprocessorExpander(preprocessorRoot, myLanguageVersion, myProcessedFiles, myIncludePaths, myDefines, List.of());
        for (Map.Entry<String, ExpandedMacro> entry : childExpander.myTouched.entrySet()) {
            String name = entry.getKey();
            ExpandedMacro before = entry.getValue();
            if (!myTouched.containsKey(name)) {
                myTouched.put(name, before);
            }
            ExpandedMacro after = myDefines.peek(name);
            if (before != after) {
                recordChange(name, before, after);
            }
        }
    }

    /**
     * Defines and undefines, as the directives of the file apply them.
     */
    private abstract class BaseContext implements CPreprocessorExpandContext {
        @Override
        public void define(String name, @Nullable List<String> parameters, CharSequence value, @Nullable CPreprocessorDefineDirective element) {
            ExpandedMacro macro = new ExpandedMacro(myLanguageVersion, name, parameters, element, value);
            // a define does not read what the name was: it is the same whatever it was
            recordChange(name, myDefines.peek(name), macro);
            touch(name);
            myDefines.put(name, macro);
        }

        @Override
        public void undefine(String name) {
            recordChange(name, myDefines.peek(name), null);
            touch(name);
            myDefines.remove(name);
        }

        private void touch(String name) {
            if (!myTouched.containsKey(name)) {
                myTouched.put(name, myDefines.peek(name));
            }
        }

        @Override
        public boolean isDefined(String name) {
            return myDefines.containsKey(name);
        }

        @Override
        public void includeComputed(String tokens) {
            List<CMacroToken> expanded = expand(new ExpandedMacro(myLanguageVersion, "#include", null, null, tokens), null);
            if (expanded.isEmpty()) {
                return;
            }
            StringBuilder name = new StringBuilder();
            boolean system = false;
            if (expanded.size() == 1 && expanded.get(0).type() == CPsiTokens.STRING_LITERAL) {
                String text = expanded.get(0).text();
                if (text.length() < 2) {
                    return;
                }
                name.append(text, 1, text.length() - 1);
            }
            else if (expanded.get(0).type() == CPsiTokens.LT && expanded.get(expanded.size() - 1).type() == CPsiTokens.GT) {
                system = true;
                for (CMacroToken token : expanded.subList(1, expanded.size() - 1)) {
                    name.append(token.text());
                }
            }
            else {
                return;
            }
            // a stringized name keeps the spaces between its tokens: Linux / LinuxPlatform . h - a path has none
            String path = name.toString().replaceAll("\\s+", "");
            if (!path.isEmpty()) {
                // the file's includes are read of its text elsewhere: what this one names is told
                VirtualFile source = sourceFile(myPreprocessorFile);
                if (source != null && !(source instanceof LightVirtualFileBase)) {
                    CIncludeWalker.noteComputedInclude(source, path);
                }
                include(path, system);
            }
        }
    }

    /**
     * Directives of the file being expanded: their text is taken out of what the C parser sees.
     */
    private final class SourceContext extends BaseContext {
        @Override
        public void removeFromSource(TextRange range) {
            myModifications.addOuterRange(range);
        }

        @Override
        public void include(String path, boolean system) {
            if (system) {
                processIndependInclude(path);
            }
            else {
                processInclude(path);
            }
        }
    }

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /**
     * Defines given as text - by the module, or predefined by the language version. A name with parameters - the
     * {@code IMPLEMENT_SIGNING_KEY_REGISTRATION()} of {@code -D'IMPLEMENT_SIGNING_KEY_REGISTRATION()='} - is a
     * function-like macro, any other an object-like one.
     */
    private static Map<String, ExpandedMacro> seedMacros(CLanguageVersion languageVersion, Map<String, String> seedDefines) {
        Map<String, ExpandedMacro> macros = new LinkedHashMap<>();
        for (Map.Entry<String, String> seed : seedDefines.entrySet()) {
            String key = seed.getKey();
            int open = key.indexOf('(');
            if (open > 0 && key.endsWith(")")) {
                String name = key.substring(0, open).trim();
                List<String> parameters = new ArrayList<>();
                String list = key.substring(open + 1, key.length() - 1).trim();
                if (!list.isEmpty()) {
                    for (String parameter : list.split(",")) {
                        parameters.add(parameter.trim());
                    }
                }
                macros.put(name, new ExpandedMacro(languageVersion, name, parameters, null, seed.getValue()));
            }
            else {
                macros.put(key, new ExpandedMacro(languageVersion, key, null, null, seed.getValue()));
            }
        }
        return macros;
    }

    /**
     * The parameters of the function-like macros defined, for conditions calling them - {@code __GLIBC_USE(LIB_EXT2)}: a
     * view of the macros, read where a condition asks - copying them for each {@code #if} costs as much as the headers
     * have macros, thousands.
     */
    private Map<String, List<String>> parametersView() {
        return new MacroView<>() {
            @Override
            public @Nullable List<String> get(Object name) {
                ExpandedMacro macro = myDefines.get(name);
                return macro == null ? null : macro.getParameters();
            }

            @Override
            public boolean containsKey(Object name) {
                return get(name) != null;
            }
        };
    }

    /**
     * The texts of the macros defined, a view as {@link #parametersView()} is.
     */
    private Map<String, String> definesView() {
        return new MacroView<>() {
            @Override
            public @Nullable String get(Object name) {
                ExpandedMacro macro = myDefines.get(name);
                return macro == null ? null : macro.getText().toString();
            }

            @Override
            public boolean containsKey(Object name) {
                return myDefines.containsKey(name);
            }
        };
    }

    /**
     * A map over {@link #myDefines} answering lookups by name; iterating it copies.
     */
    private abstract class MacroView<V> extends AbstractMap<String, V> {
        @Override
        public Set<Entry<String, V>> entrySet() {
            Map<String, V> copy = new LinkedHashMap<>();
            for (String name : myDefines.keySet()) {
                V value = get(name);
                if (value != null) {
                    copy.put(name, value);
                }
            }
            return copy.entrySet();
        }
    }

    /**
     * Picks the branch of a conditional that is really compiled. The block is a flat run of keyword, condition
     * and body, so the branches are scanned in source order and the first one whose condition holds wins -
     * which is what makes {@code #elif} chains behave, with {@code #else} as the branch that always holds.
     */
    private CPsiSharpIfBody selectActiveBody(CPreprocessorIfBlock element) {
        Map<String, String> defines = definesView();
        Map<String, List<String>> parameters = parametersView();
        BranchKind kind = null;
        StringBuilder condition = new StringBuilder();

        for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            IElementType type = child.getNode().getElementType();

            if (type == CPreprocessorTokenTypes.S_IF_KEYWORD) {
                kind = BranchKind.IF;
                condition.setLength(0);
            }
            else if (type == CPreprocessorTokenTypes.S_IFDEF_KEYWORD) {
                kind = BranchKind.IFDEF;
                condition.setLength(0);
            }
            else if (type == CPreprocessorTokenTypes.S_IFNDEF_KEYWORD) {
                kind = BranchKind.IFNDEF;
                condition.setLength(0);
            }
            else if (type == CPreprocessorTokenTypes.S_ELIF_KEYWORD) {
                kind = BranchKind.ELIF;
                condition.setLength(0);
            }
            else if (type == CPreprocessorTokenTypes.S_ELSE_KEYWORD) {
                kind = BranchKind.ELSE;
                condition.setLength(0);
            }
            else if (child instanceof CPsiSharpIfBody) {
                if (kind != null && isBranchActive(kind, condition.toString(), defines, parameters)) {
                    return (CPsiSharpIfBody) child;
                }
                kind = null;
            }
            else if (kind != null) {
                condition.append(child.getText());
            }
        }
        return null;
    }

    private static boolean isBranchActive(BranchKind kind, String condition, Map<String, String> defines, Map<String, List<String>> parameters) {
        return switch (kind) {
            case IFDEF -> defines.containsKey(condition.trim());
            case IFNDEF -> !defines.containsKey(condition.trim());
            case ELSE -> true;
            case IF, ELIF -> CPreprocessorConditionEvaluator.evaluate(condition, defines, parameters);
        };
    }

    private enum BranchKind {
        IF,
        IFDEF,
        IFNDEF,
        ELIF,
        ELSE
    }

    private void addOuterRange(int startOffset, int endOffset) {
        if (endOffset > startOffset) {
            myModifications.addOuterRange(new TextRange(startOffset, endOffset));
        }
    }

    /**
     * Ranges of the conditional branches which this expansion excluded, for painting them as inactive code.
     */
    public List<TextRange> getInactiveRanges() {
        return myInactiveRanges;
    }

    public CharSequence buildText(CharSequence sequence) {
        return rangeCollector.applyTemplateDataModifications(sequence, myModifications);
    }

    public CPreprocessorDirectiveCollector getRangeCollector() {
        return rangeCollector;
    }

    public CLanguageVersion getLanguageVersion() {
        return myLanguageVersion;
    }

    /**
     * The names of the macros defined once the file is expanded.
     */
    public java.util.Set<String> getMacroNames() {
        return java.util.Collections.unmodifiableSet(myDefines.keySet());
    }

    @Nullable
    public ExpandedMacro getMacro(@NotNull String name) {
        return myDefines.get(name);
    }

    /**
     * The macro {@code name} is at {@code offset} of the text the C lexer reads - defined by the last {@code #define}
     * before it and not undefined since; {@code -1} for the macro at the end of the file.
     */
    public @Nullable ExpandedMacro getMacroAt(String name, int offset) {
        List<MacroChange> changes = offset < 0 ? null : myChanges.get(name);
        if (changes == null) {
            return myDefines.get(name);
        }
        ExpandedMacro macro = null;
        for (MacroChange change : changes) {
            // a directive is removed from that text, so one right before a use has the use's offset
            if (change.offset() > offset) {
                break;
            }
            macro = change.macro();
        }
        return macro;
    }

    /**
     * Records that the directive being expanded makes {@code name}, which was {@code before}, {@code macro}.
     */
    private void recordChange(String name, @Nullable ExpandedMacro before, @Nullable ExpandedMacro macro) {
        if (myDirectiveOffset < 0) {
            return;
        }
        List<MacroChange> changes = myChanges.get(name);
        if (changes == null) {
            changes = new ArrayList<>(2);
            changes.add(new MacroChange(-1, before));
            myChanges.put(name, changes);
        }
        changes.add(new MacroChange(templateOffsetOf(myDirectiveOffset), macro));
    }

    /**
     * Where {@code sourceOffset} is in the text the C lexer reads - the file without its directives and inactive
     * branches, the ranges {@link #myModifications} has removed so far, which are those before it.
     */
    private int templateOffsetOf(int sourceOffset) {
        int removed = 0;
        for (TextRange range : myModifications.myOuterAndRemoveRanges) {
            if (range instanceof CPreprocessorDirectiveCollector.RangeToRemove) {
                continue;
            }
            if (range.getEndOffset() <= sourceOffset) {
                removed += range.getLength();
            }
            else if (range.getStartOffset() < sourceOffset) {
                removed += sourceOffset - range.getStartOffset();
            }
        }
        return sourceOffset - removed;
    }

    // -----------------------------------------------------------------------
    // Expansion
    // -----------------------------------------------------------------------

    /**
     * The tokens one use of {@code macro} stands for: the arguments of a function-like macro substituted into its
     * body - {@code #} stringizing, {@code ##} pasting, {@code __VA_ARGS__} - and the result rescanned for further
     * macros. A macro is not expanded again inside its own expansion, which is what stops self-reference.
     *
     * @param arguments the argument tokens of a function-like macro, {@code null} for an object-like one
     */
    public List<CMacroToken> expand(ExpandedMacro macro, @Nullable List<List<CMacroToken>> arguments) {
        return expand(macro, arguments, -1);
    }

    /**
     * The same, for a use at {@code offset} of the file: the macros its expansion uses are those defined there.
     */
    public List<CMacroToken> expand(ExpandedMacro macro, @Nullable List<List<CMacroToken>> arguments, int offset) {
        boolean top = myExpansionBudget < 0;
        if (top) {
            myExpansionBudget = EXPANSION_BUDGET;
        }
        try {
            return expand(macro, arguments, new HashSet<>(), offset);
        }
        finally {
            if (top) {
                myExpansionBudget = -1;
            }
        }
    }

    /**
     * The tokens one use of a macro may expand to, through all the macros it uses: the metaprogramming of a header -
     * the repetition macros of a preprocessor library - can grow beyond what is worth expanding for an editor; past
     * it, macros are left as names.
     */
    private static final int EXPANSION_BUDGET = 200_000;

    /**
     * What is left of {@link #EXPANSION_BUDGET} for the expansion going on; -1 between them.
     */
    private int myExpansionBudget = -1;

    private List<CMacroToken> expand(ExpandedMacro macro, @Nullable List<List<CMacroToken>> arguments, Set<String> disabled, int offset) {
        List<CMacroToken> tokens = macro.isFunctionLike() ? substitute(macro, arguments == null ? List.of() : arguments, disabled, offset) : macro.getBody();

        Set<String> inner = new HashSet<>(disabled);
        inner.add(macro.getName());
        return rescan(tokens, inner, offset);
    }

    private List<CMacroToken> substitute(ExpandedMacro macro, List<List<CMacroToken>> arguments, Set<String> disabled, int offset) {
        List<String> parameters = macro.getParameters();
        List<CMacroToken> body = macro.getBody();
        List<CMacroToken> result = new ArrayList<>();
        // an argument is expanded once however many times its parameter is used: expanding it for each use makes the
        // nested macros of a preprocessor library exponential
        Map<List<CMacroToken>, List<CMacroToken>> expanded = new IdentityHashMap<>();

        for (int i = 0; i < body.size(); i++) {
            CMacroToken token = body.get(i);

            if (token.type() == CPsiTokens.SHARP && i + 1 < body.size()) {
                List<CMacroToken> argument = argumentOf(parameters, arguments, body.get(i + 1));
                if (argument != null) {
                    result.add(stringize(argument));
                    i++;
                    continue;
                }
            }

            List<CMacroToken> argument = argumentOf(parameters, arguments, token);
            if (argument == null) {
                result.add(token);
            }
            else {
                // an operand of ## is pasted as written, any other argument is expanded first
                boolean pasted = i > 0 && body.get(i - 1).type() == CPsiTokens.SHARPSHARP
                    || i + 1 < body.size() && body.get(i + 1).type() == CPsiTokens.SHARPSHARP;
                result.addAll(pasted ? argument : expanded.computeIfAbsent(argument, it -> rescan(it, disabled, offset)));
            }
        }
        return paste(result);
    }

    private static @Nullable List<CMacroToken> argumentOf(List<String> parameters, List<List<CMacroToken>> arguments, CMacroToken token) {
        if (token.type() != CPsiTokens.IDENTIFIER) {
            return null;
        }

        int variadic = parameters.indexOf("...");
        if (variadic >= 0 && token.text().equals("__VA_ARGS__")) {
            List<CMacroToken> joined = new ArrayList<>();
            for (int i = variadic; i < arguments.size(); i++) {
                if (i > variadic) {
                    joined.add(new CMacroToken(CPsiTokens.COMMA, ","));
                }
                joined.addAll(arguments.get(i));
            }
            return joined;
        }

        int index = parameters.indexOf(token.text());
        if (index < 0) {
            return null;
        }
        return index < arguments.size() ? arguments.get(index) : List.of();
    }

    private static CMacroToken stringize(List<CMacroToken> argument) {
        StringBuilder text = new StringBuilder("\"");
        for (int i = 0; i < argument.size(); i++) {
            if (i > 0) {
                text.append(' ');
            }
            String part = argument.get(i).text();
            text.append(part.replace("\\", "\\\\").replace("\"", "\\\""));
        }
        return new CMacroToken(CPsiTokens.STRING_LITERAL, text.append('"').toString());
    }

    /**
     * Joins the operands of every {@code ##} into one token, re-lexed; an operand pair which does not lex as one
     * token stays two.
     */
    private List<CMacroToken> paste(List<CMacroToken> tokens) {
        List<CMacroToken> result = new ArrayList<>(tokens.size());
        for (int i = 0; i < tokens.size(); i++) {
            CMacroToken token = tokens.get(i);
            if (token.type() == CPsiTokens.SHARPSHARP && !result.isEmpty() && i + 1 < tokens.size()) {
                CMacroToken left = result.remove(result.size() - 1);
                CMacroToken right = tokens.get(++i);
                List<CMacroToken> joined = ExpandedMacro.lex(myLanguageVersion, left.text() + right.text());
                if (joined.size() == 1) {
                    result.add(joined.get(0));
                }
                else {
                    result.add(left);
                    result.add(right);
                }
            }
            else {
                result.add(token);
            }
        }
        return result;
    }

    /**
     * Expands the macros used in {@code tokens} - which is how a macro body using another macro, or an argument
     * naming one, ends up as plain tokens.
     */
    private List<CMacroToken> rescan(List<CMacroToken> tokens, Set<String> disabled, int offset) {
        List<CMacroToken> result = new ArrayList<>(tokens.size());
        if (myExpansionBudget >= 0) {
            myExpansionBudget = Math.max(0, myExpansionBudget - tokens.size());
        }
        for (int i = 0; i < tokens.size(); i++) {
            CMacroToken token = tokens.get(i);
            ExpandedMacro macro = token.type() == CPsiTokens.IDENTIFIER && !disabled.contains(token.text()) && myExpansionBudget != 0
                ? getMacroAt(token.text(), offset) : null;
            if (macro == null) {
                result.add(token);
            }
            else if (!macro.isFunctionLike()) {
                result.addAll(expand(macro, null, disabled, offset));
            }
            else {
                int close = i + 1 < tokens.size() && tokens.get(i + 1).type() == CPsiTokens.LPARENTH ? closingParenthesis(tokens, i + 1) : -1;
                if (close < 0) {
                    // a function-like macro name which is not called stays a name
                    result.add(token);
                }
                else {
                    result.addAll(expand(macro, splitArguments(tokens.subList(i + 2, close)), disabled, offset));
                    i = close;
                }
            }
        }
        return result;
    }

    private static int closingParenthesis(List<CMacroToken> tokens, int open) {
        int depth = 0;
        for (int i = open; i < tokens.size(); i++) {
            IElementType type = tokens.get(i).type();
            if (type == CPsiTokens.LPARENTH) {
                depth++;
            }
            else if (type == CPsiTokens.RPARENTH && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Splits the tokens between the parentheses of a macro call at its top-level commas.
     */
    public static List<List<CMacroToken>> splitArguments(List<CMacroToken> tokens) {
        List<List<CMacroToken>> arguments = new ArrayList<>();
        if (tokens.isEmpty()) {
            return arguments;
        }
        List<CMacroToken> current = new ArrayList<>();
        int depth = 0;
        for (CMacroToken token : tokens) {
            if (token.type() == CPsiTokens.COMMA && depth == 0) {
                arguments.add(current);
                current = new ArrayList<>();
                continue;
            }
            if (token.type() == CPsiTokens.LPARENTH) {
                depth++;
            }
            else if (token.type() == CPsiTokens.RPARENTH) {
                depth--;
            }
            current.add(token);
        }
        arguments.add(current);
        return arguments;
    }
}
