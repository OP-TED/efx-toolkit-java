/*
 * Copyright 2026 European Union
 *
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by the European
 * Commission – subsequent versions of the EUPL (the "Licence"); You may not use this work except in
 * compliance with the Licence. You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the Licence
 * is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the Licence for the specific language governing permissions and limitations under
 * the Licence.
 */
package eu.europa.ted.efx.interfaces;

import java.io.IOException;
import java.nio.file.Path;

import eu.europa.ted.efx.model.references.Notation;

/**
 * Converts references throughout an EFX template file between field and entity notation.
 * Included files supply context. The result keeps the include directives and leaves the files
 * on disk unchanged. The include resolver in the rewriter's {@code TranslatorOptions} takes
 * precedence over the file directory. Text input containing includes requires a resolver.
 *
 * If the SDK cannot establish an equivalent selection, the reference keeps its original
 * form. Simplification can change predicates and the resulting target script. When the
 * lexer or parser reports a syntax error and the error listener returns normally, the
 * rewriter returns the original source. Check the listener before saving the result.
 *
 * Register a custom implementation with {@code @SdkComponent} for
 * {@code EFX_TEMPLATE_REWRITER}. The factory calls a public constructor taking
 * {@code SymbolResolver, ScriptGenerator, BaseErrorListener, TranslatorOptions} in that order.
 * The dependency factory receives the same qualifier when it creates the symbol resolver
 * and script generator.
 */
public interface EfxTemplateRewriter {

  /**
   * Rewrite references in the requested notation, keeping the surrounding EFX source.
   *
   * @param source the EFX template to rewrite
   * @param notation the desired notation for the references
   * @return the rewritten EFX source
   * @throws eu.europa.ted.efx.exceptions.TranslatorConfigurationException if the text contains
   *         an include directive and the rewriter has no include resolver
   * @throws java.io.UncheckedIOException if an included file cannot be read
   */
  String rewriteTemplate(String source, Notation notation);

  /**
   * Rewrite references in the requested notation, keeping the surrounding EFX source.
   *
   * @param file the file to read, used as the base for relative includes
   * @param notation the desired notation for the references
   * @return the rewritten EFX source
   * @throws IOException if the file cannot be read or its directory cannot be resolved
   * @throws java.io.UncheckedIOException if an included file cannot be read
   */
  String rewriteTemplate(Path file, Notation notation) throws IOException;

  /**
   * Rewrite references and simplify predicates that select the same occurrences.
   *
   * @param source the EFX template to rewrite
   * @param notation the desired notation for the references
   * @return the rewritten EFX source
   * @throws eu.europa.ted.efx.exceptions.TranslatorConfigurationException if the text contains
   *         an include directive and the rewriter has no include resolver
   * @throws java.io.UncheckedIOException if an included file cannot be read
   */
  String simplifyTemplate(String source, Notation notation);

  /**
   * Rewrite references and simplify predicates that select the same occurrences.
   *
   * @param file the file to read, used as the base for relative includes
   * @param notation the desired notation for the references
   * @return the rewritten EFX source
   * @throws IOException if the file cannot be read or its directory cannot be resolved
   * @throws java.io.UncheckedIOException if an included file cannot be read
   */
  String simplifyTemplate(Path file, Notation notation) throws IOException;
}
