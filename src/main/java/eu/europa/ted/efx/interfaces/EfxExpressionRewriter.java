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

import eu.europa.ted.efx.model.references.Notation;

/**
 * Converts references in a standalone EFX expression or selector between field and entity notation.
 * Declared parameters stay in the source. No parameter values or notice are needed.
 *
 * If the SDK cannot establish an equivalent selection, the reference keeps its original
 * form. Simplification can change predicates and the resulting target script. When the
 * lexer or parser reports a syntax error and the error listener returns normally, the
 * rewriter returns the original source. Check the listener before saving the result.
 *
 * Register a custom implementation with {@code @SdkComponent} for
 * {@code EFX_EXPRESSION_REWRITER}. The factory calls a public constructor taking
 * {@code SymbolResolver, BaseErrorListener} in that order.
 * The dependency factory receives the same qualifier when it creates the symbol resolver.
 */
public interface EfxExpressionRewriter {

  /**
   * Rewrite references in the requested notation, keeping the surrounding EFX source.
   *
   * @param source the EFX expression to rewrite
   * @param notation the desired notation for the references
   * @return the rewritten EFX source
   */
  String rewriteExpression(String source, Notation notation);

  /**
   * Rewrite references and simplify predicates that select the same occurrences.
   *
   * @param source the EFX expression to rewrite
   * @param notation the desired notation for the references
   * @return the rewritten EFX source
   */
  String simplifyExpression(String source, Notation notation);
}
