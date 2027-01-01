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
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Function;
import java.util.function.Supplier;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.tree.ParseTree;

import eu.europa.ted.efx.includes.IncludeProcessor;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.parser.EfxErrorReportingLexer;
import eu.europa.ted.efx.rewriter.EntityTypePredicate;
import eu.europa.ted.efx.rewriter.ScopedReferenceRewriter.Pass;
import eu.europa.ted.efx.rewriter.SourceEdits;
import eu.europa.ted.efx.sdk2.EfxParser;

/**
 * Rewrites the main file while resolving names across its includes. Rules and templates
 * need the same scopes as their translators. Each pass uses a fresh listener and stops
 * after the walk, before the translator generates any output.
 */
final class FileRewriter {
  private final Supplier<? extends TranslatorListener> listeners;
  private final Function<EfxParser, ParseTree> fileRule;
  private final TranslatorOptions options;

  /**
   * Match each file grammar to its listener so declarations are in scope at each use.
   *
   * @param listeners creates a fresh listener for this kind of file
   * @param fileRule the parser entry point for the complete file
   * @param options the translation settings, including any custom include resolver
   */
  FileRewriter(Supplier<? extends TranslatorListener> listeners,
      Function<EfxParser, ParseTree> fileRule, TranslatorOptions options) {
    this.listeners = listeners;
    this.fileRule = fileRule;
    this.options = options;
  }

  /**
   * Resolve includes relative to the file unless the caller supplied a resolver.
   *
   * @param file the original source file
   * @param notation the requested notation
   * @param simplify whether to simplify predicates as well as rewrite references
   * @return the rewritten EFX text, leaving the files on disk unchanged
   * @throws IOException if the main file or its directory cannot be read
   */
  String rewrite(Path file, Notation notation, boolean simplify) throws IOException {
    return this.rewriteSource(Files.readString(file), notation,
        TranslatorListener.fileOptions(file, this.options), simplify ? Pass.SIMPLIFY : Pass.REFERENCES);
  }

  /**
   * Use the caller's resolver for include directives in the supplied text.
   *
   * @param source the original EFX text
   * @param notation the requested notation
   * @param simplify whether to simplify predicates as well as rewrite references
   * @return the rewritten EFX text
   */
  String rewrite(String source, Notation notation, boolean simplify) {
    return this.rewriteSource(source, notation, this.options, simplify ? Pass.SIMPLIFY : Pass.REFERENCES);
  }

  private String rewriteSource(String source, Notation notation, TranslatorOptions settings, Pass pass) {
    var listener = this.listeners.get();
    try {
      var input = new IncludeProcessor(settings.getIncludedFileResolver()).resolve(CharStreams.fromString(source));
      var lexer = new EfxErrorReportingLexer(input);
      var parser = listener.parserOf(lexer);
      var tree = this.fileRule.apply(parser);
      if (lexer.getNumberOfSyntaxErrors() > 0 || parser.getNumberOfSyntaxErrors() > 0) {
        return source;
      }
      var edits = new SourceEdits(source, input, parser.getTokenStream());
      listener.startTranslation();
      var typeFilterEdits = pass == Pass.SIMPLIFY ? new SourceEdits(source, input, parser.getTokenStream()) : null;
      listener.expressions.rewriteReferences(edits, typeFilterEdits, notation, pass != Pass.REFERENCES);
      listener.walk(tree);
      // A type filter can expose new properties to later expressions and nested lines.
      return EntityTypePredicate.apply(edits, typeFilterEdits, normalised ->
          this.rewriteSource(normalised, notation, settings, Pass.AFTER_TYPE_FILTER));
    } catch (IOException e) {
      throw new UncheckedIOException("Include resolution failed during EFX source rewriting", e);
    }
  }
}
