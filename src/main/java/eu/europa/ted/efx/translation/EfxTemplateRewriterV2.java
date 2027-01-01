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

import java.io.IOException;
import java.nio.file.Path;

import org.antlr.v4.runtime.BaseErrorListener;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.interfaces.EfxTemplateRewriter;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.sdk2.EfxTemplateTranslatorV2;
import eu.europa.ted.efx.sdk2.EfxParser;

/** Rewrites EFX 2 references in template files. */
@SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_TEMPLATE_REWRITER)
public final class EfxTemplateRewriterV2 implements EfxTemplateRewriter {
  private final FileRewriter files;

  /**
   * Use the SDK grammar and symbol resolver to interpret the original references.
   *
   * @param symbols field, node and entity definitions for this SDK
   * @param script the generator used to resolve expressions in the original context
   * @param errors the listener for lexer and parser errors, or {@code null} for ANTLR defaults
   * @param options the settings to use for included files
   */
  public EfxTemplateRewriterV2(SymbolResolver symbols, ScriptGenerator script,
      BaseErrorListener errors, TranslatorOptions options) {
    // The listener stops before rendering, so this walk needs no output generator.
    this.files = new FileRewriter(() -> new EfxTemplateTranslatorV2(null, symbols, script, errors),
        EfxParser::templateFile, options);
  }

  @Override
  public String rewriteTemplate(String source, Notation notation) {
    return this.files.rewrite(source, notation, false);
  }

  @Override
  public String rewriteTemplate(Path file, Notation notation) throws IOException {
    return this.files.rewrite(file, notation, false);
  }

  @Override
  public String simplifyTemplate(String source, Notation notation) {
    return this.files.rewrite(source, notation, true);
  }

  @Override
  public String simplifyTemplate(Path file, Notation notation) throws IOException {
    return this.files.rewrite(file, notation, true);
  }
}
