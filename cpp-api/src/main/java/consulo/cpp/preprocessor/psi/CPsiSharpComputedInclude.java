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
package consulo.cpp.preprocessor.psi;

import consulo.annotation.access.RequiredReadAction;
import consulo.cpp.preprocessor.expand.CPreprocessorExpandContext;

/**
 * {@code #include MACRO(args)}: an include whose name its macros make - {@code COMPILED_PLATFORM_HEADER(Platform.h)} of
 * Unreal, expanding to {@code "Linux/LinuxPlatform.h"}.
 *
 * @author VISTALL
 * @since 2026-12-15
 */
public interface CPsiSharpComputedInclude extends CPreprocessorDirective {
    /**
     * What follows {@code #include}, as written.
     */
    String getIncludeTokens();

    @Override
    @RequiredReadAction
    default void expand(CPreprocessorExpandContext context) {
        context.removeFromSource(getTextRange());
        context.includeComputed(getIncludeTokens());
    }
}
