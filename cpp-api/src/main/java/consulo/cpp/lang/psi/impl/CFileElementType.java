package consulo.cpp.lang.psi.impl;

import consulo.cpp.lang.version.CLanguageVersion;
import consulo.cpp.lang.version.CLanguageVersions;
import consulo.cpp.moduleAware.CDefineEnv;
import consulo.cpp.preprocessor.CPreprocessorLanguage;
import consulo.cpp.preprocessor.expand.CPreprocessorDirectiveCollector;
import consulo.cpp.preprocessor.expand.PreprocessorExpander;
import consulo.cpp.preprocessor.fileProvider.CFileViewProvider;
import consulo.language.Language;
import consulo.language.ast.ASTNode;
import consulo.language.file.FileViewProvider;
import consulo.language.file.LanguageFileType;
import consulo.language.file.light.LightVirtualFile;
import consulo.language.impl.DebugUtil;
import consulo.language.impl.ast.FileElement;
import consulo.language.impl.ast.SharedImplUtil;
import consulo.language.impl.ast.TreeElement;
import consulo.language.impl.file.SingleRootFileViewProvider;
import consulo.language.impl.psi.PsiFileImpl;
import consulo.language.impl.psi.template.TemplateDataElementType;
import consulo.language.psi.PsiElement;
import consulo.language.psi.PsiFile;
import consulo.language.psi.PsiManager;
import consulo.cpp.lang.psi.CElementTypes;
import consulo.language.psi.stub.DefaultStubBuilder;
import consulo.language.psi.stub.IStubFileElementType;
import consulo.language.psi.stub.IndexingDataKeys;
import consulo.language.psi.stub.PsiFileStub;
import consulo.language.psi.stub.StubBuilder;
import consulo.language.psi.stub.StubElement;
import consulo.language.util.CharTable;
import consulo.language.version.LanguageVersion;
import consulo.localize.LocalizeValue;
import consulo.ui.image.Image;
import consulo.util.lang.LocalTimeCounter;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import consulo.cpp.lang.CLanguage;

/**
 * @author VISTALL
 * @see TemplateDataElementType
 * @since 15:16/2020-07-31
 */
public class CFileElementType extends IStubFileElementType<PsiFileStub<PsiFile>> {
    public static final CFileElementType INSTANCE = new CFileElementType();

    public CFileElementType() {
        super(CLanguage.INSTANCE);
    }

    /**
     * The declarations outside function bodies have stubs, for Go to Class, Go to Symbol and the project view to read
     * without parsing. Building them parses the file - expanding its macros, following its includes - as indexing its
     * declarations needs; the bodies of functions are not walked.
     */
    @Override
    public StubBuilder getBuilder() {
        return new DefaultStubBuilder() {
            @Override
            public boolean skipChildProcessingWhenBuildingStubs(ASTNode parent, ASTNode node) {
                return parent.getElementType() == CElementTypes.CODE_BLOCK;
            }
        };
    }

    @Override
    public int getStubVersion() {
        return 12;
    }

    @Override
    protected ASTNode doParseContents(@NotNull ASTNode chameleon, @NotNull PsiElement psi) {
        final CharTable charTable = SharedImplUtil.findCharTableByTree(chameleon);

        CFileViewProvider viewProvider = (CFileViewProvider) ((PsiFile) psi).getViewProvider();

        PsiFile preprocessorFile = viewProvider.getPsi(CPreprocessorLanguage.INSTANCE);

        CLanguageVersion languageVersion = CLanguageVersions.of(psi);

        PreprocessorExpander expander =
            new PreprocessorExpander(preprocessorFile, languageVersion, CDefineEnv.includeRootsFor(psi), CDefineEnv.seedFor(psi),
                CDefineEnv.forcedIncludesFor(psi));

        CharSequence sourceCode = chameleon.getChars();

        CharSequence onlyCSourceCode = expander.buildText(sourceCode);

        CPreprocessorDirectiveCollector collector = expander.getRangeCollector();

        final PsiFile templatePsiFile = createPsiFileFromSource(CLanguage.INSTANCE, languageVersion, onlyCSourceCode, (PsiFile) psi, expander);
        final FileElement templateFileElement = ((PsiFileImpl) templatePsiFile).calcTreeElement();

        return DebugUtil.performPsiModification("template language parsing", () -> {
            collector.insertOuterElementsAndRemoveRanges(templateFileElement, sourceCode, charTable, templateFileElement.getPsi().getLanguage());

            TreeElement childNode = templateFileElement.getFirstChildNode();

            DebugUtil.checkTreeStructure(templateFileElement);
            DebugUtil.checkTreeStructure(chameleon);

            return childNode;
        });
    }

    protected PsiFile createPsiFileFromSource(final Language language,
                                              CLanguageVersion languageVersion,
                                              CharSequence sourceCode,
                                              PsiFile realFile,
                                              PreprocessorExpander expander) {
        PsiManager manager = realFile.getManager();
        LightVirtualFile virtualFile = new LightVirtualFile("foo", createTemplateFakeFileType(language), sourceCode, LocalTimeCounter.currentTime());
        // the directive-free text is parsed with the version of the real file, not resolved again for the light one
        virtualFile.putUserData(LanguageVersion.KEY, languageVersion);
        // and its elements read the module-aware options of the real file: through it as their original file, or the
        // options attached to it when it is parsed for one stored variant
        virtualFile.setOriginalFile(realFile.getViewProvider().getVirtualFile());

        FileViewProvider viewProvider = new SingleRootFileViewProvider(manager, virtualFile, false) {
            @Override
            @NotNull
            public Language getBaseLanguage() {
                return language;
            }

            @Override
            protected
            @Nullable
            PsiFile createFile(@NotNull Language lang) {
                PsiFile file = super.createFile(lang);
                if (file == null) {
                    return null;
                }

                PsiFileImpl fileImpl = (PsiFileImpl) file;
                fileImpl.setContentElementType(CFileInnerElementType.INSTANCE);
                return fileImpl;
            }
        };

        viewProvider.putUserData(PreprocessorExpander.EXPANDER_KEY, expander);

        // Since we're already inside a template language PSI that was built regardless of the file size (for whatever reason),
        // there should also be no file size checks for template data files.
        SingleRootFileViewProvider.doNotCheckFileSizeLimit(virtualFile);

        PsiFile templateFile = viewProvider.getPsi(language);
        if (templateFile != null) {
            templateFile.putUserData(IndexingDataKeys.INDEX_OPTIONS, realFile.getUserData(IndexingDataKeys.INDEX_OPTIONS));
        }
        return templateFile;
    }

    protected LanguageFileType createTemplateFakeFileType(final Language language) {
        return new TemplateFileType(language);
    }

    protected static class TemplateFileType extends LanguageFileType {
        private final Language myLanguage;

        protected TemplateFileType(final Language language) {
            super(language);
            myLanguage = language;
        }

        @Override
        @NotNull
        public String getDefaultExtension() {
            return "";
        }

        @Override
        @NotNull
        @NonNls
        public LocalizeValue getDescription() {
            return LocalizeValue.localizeTODO("fake for language" + myLanguage.getID());
        }

        @Override
        @Nullable
        public Image getIcon() {
            return null;
        }

        @Override
        @NotNull
        @NonNls
        public String getId() {
            return myLanguage.getID();
        }
    }
}
