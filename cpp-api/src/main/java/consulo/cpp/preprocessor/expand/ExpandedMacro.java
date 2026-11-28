package consulo.cpp.preprocessor.expand;

import consulo.cpp.preprocessor.CPreprocessorLanguage;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiManager;
import consulo.language.psi.util.PsiTreeUtil;
import consulo.project.Project;
import consulo.virtualFileSystem.light.LightVirtualFileBase;
import consulo.virtualFileSystem.VirtualFile;
import consulo.cpp.lang.psi.CPsiTokens;
import consulo.cpp.lang.version.CLanguageVersion;
import consulo.cpp.preprocessor.psi.CPreprocessorDefineDirective;
import consulo.language.ast.IElementType;
import consulo.language.lexer.Lexer;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A macro in scope: its name, the parameters of a function-like one, and its replacement text, which is lexed into
 * {@link #getBody() tokens} on first use. Whitespace and comments are no part of the body - only the tokens the
 * parser will see.
 *
 * @author VISTALL
 * @since 21:52/2020-07-31
 */
public class ExpandedMacro {
    private final CLanguageVersion myLanguageVersion;
    private final String myName;
    private final @Nullable List<String> myParameters;
    private final @Nullable CPreprocessorDefineDirective myElement;
    private final CharSequence myText;
    /**
     * Where a detached macro is defined, to find its directive again: a cache keeps the place, not the tree.
     */
    private final @Nullable Project myProject;
    private final @Nullable VirtualFile mySourceFile;
    private final int mySourceOffset;

    private @Nullable List<CMacroToken> myBody;
    /**
     * Its detached copy, made once: the caches of every header including the one defining it share it.
     */
    private volatile @Nullable ExpandedMacro myDetached;

    public ExpandedMacro(CLanguageVersion languageVersion,
                         String name,
                         @Nullable List<String> parameters,
                         @Nullable CPreprocessorDefineDirective element,
                         CharSequence text) {
        this(languageVersion, name, parameters, element, text, null, null, -1);
    }

    private ExpandedMacro(CLanguageVersion languageVersion,
                          String name,
                          @Nullable List<String> parameters,
                          @Nullable CPreprocessorDefineDirective element,
                          CharSequence text,
                          @Nullable Project project,
                          @Nullable VirtualFile sourceFile,
                          int sourceOffset) {
        myLanguageVersion = languageVersion;
        myName = name;
        myParameters = parameters;
        myElement = element;
        myText = text;
        myProject = project;
        mySourceFile = sourceFile;
        mySourceOffset = sourceOffset;
    }

    public String getName() {
        return myName;
    }

    /**
     * The parameters of a function-like macro, {@code null} for an object-like one.
     */
    public @Nullable List<String> getParameters() {
        return myParameters;
    }

    public boolean isFunctionLike() {
        return myParameters != null;
    }

    public CharSequence getText() {
        return myText;
    }

    public @Nullable CPreprocessorDefineDirective getElement() {
        if (myElement != null || mySourceFile == null || myProject == null || !mySourceFile.isValid() || myProject.isDisposed()) {
            return myElement;
        }
        PsiFile file = PsiManager.getInstance(myProject).findFile(mySourceFile);
        PsiFile root = file == null ? null : file.getViewProvider().getPsi(CPreprocessorLanguage.INSTANCE);
        if (root == null) {
            return null;
        }
        return PsiTreeUtil.getParentOfType(root.findElementAt(mySourceOffset), CPreprocessorDefineDirective.class, false);
    }

    /**
     * The same macro without its directive and with its text copied: what a cache kept beyond the expansion compares,
     * not holding the tree of the file that defined it - a copy indexing parses, kept alive with all its C tree.
     */
    public ExpandedMacro detached() {
        if (myElement == null && myText instanceof String) {
            return this;
        }
        return new ExpandedMacro(myLanguageVersion, myName, myParameters, null, myText.toString());
    }

    /**
     * The same, keeping where the directive is - in a file of the project, not a copy - to find it again.
     */
    public ExpandedMacro detachedKeepingSource() {
        ExpandedMacro known = myDetached;
        if (known != null) {
            return known;
        }
        ExpandedMacro made = makeDetachedKeepingSource();
        myDetached = made;
        return made;
    }

    private ExpandedMacro makeDetachedKeepingSource() {
        CPreprocessorDefineDirective element = myElement;
        if (element == null || !element.isValid()) {
            return detached();
        }
        PsiFile file = element.getContainingFile();
        VirtualFile virtualFile = file == null ? null : file.getVirtualFile();
        if (virtualFile == null || virtualFile instanceof LightVirtualFileBase) {
            return detached();
        }
        return new ExpandedMacro(myLanguageVersion, myName, myParameters, null, myText.toString(), element.getProject(), virtualFile,
            element.getTextRange().getStartOffset());
    }

    public List<CMacroToken> getBody() {
        List<CMacroToken> body = myBody;
        if (body == null) {
            myBody = body = Collections.unmodifiableList(lex(myLanguageVersion, myText));
        }
        return body;
    }

    /**
     * The significant tokens of {@code text}: no whitespace, no comments, no line continuations.
     */
    public static List<CMacroToken> lex(CLanguageVersion languageVersion, CharSequence text) {
        List<CMacroToken> tokens = new ArrayList<>();
        Lexer lexer = languageVersion.createLexer();
        lexer.start(text);

        IElementType type;
        while ((type = lexer.getTokenType()) != null) {
            if (!languageVersion.getWhitespaceTokens().contains(type)
                && !languageVersion.getCommentTokens().contains(type)
                && type != CPsiTokens.NEXT_LINE) {
                tokens.add(new CMacroToken(type, lexer.getTokenText()));
            }
            lexer.advance();
        }
        return tokens;
    }
}
