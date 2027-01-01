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
package eu.europa.ted.efx.translation;

import org.antlr.v4.runtime.BaseErrorListener;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.interfaces.EfxExpressionRewriter;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.rewriter.EfxReferenceRewriter;

/** Rewrites EFX 2 references in standalone expressions and selectors. */
@SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_EXPRESSION_REWRITER)
public final class EfxExpressionRewriterV2 implements EfxExpressionRewriter {
  private final EfxReferenceRewriter references;

  /**
   * Use the SDK grammar and symbol resolver to interpret the original references.
   *
   * @param symbols field, node and entity definitions for this SDK
   * @param errors the listener for lexer and parser errors, or {@code null} for ANTLR defaults
   */
  public EfxExpressionRewriterV2(SymbolResolver symbols, BaseErrorListener errors) {
    this.references = new EfxReferenceRewriter(symbols, lexer -> TranslatorListener.parserOf(lexer, errors));
  }

  @Override
  public String rewriteExpression(String source, Notation notation) {
    return this.references.rewrite(source, notation);
  }

  @Override
  public String simplifyExpression(String source, Notation notation) {
    return this.references.simplify(source, notation);
  }
}
