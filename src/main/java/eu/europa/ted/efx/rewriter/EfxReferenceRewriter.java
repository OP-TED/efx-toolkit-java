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
package eu.europa.ted.efx.rewriter;

import java.util.function.Function;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.ParseTreeWalker;

import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.CombinedText;
import eu.europa.ted.efx.model.LineMap;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.parser.EfxErrorReportingLexer;
import eu.europa.ted.efx.references.EfxReferenceResolver;
import eu.europa.ted.efx.rewriter.ScopedReferenceRewriter.Pass;
import eu.europa.ted.efx.sdk2.EfxBaseListener;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser;

/**
 * Converts references in standalone SDK 2 expressions between entity and field notation.
 * Resolves lexical scopes without evaluating expressions or binding parameter values.
 */
public final class EfxReferenceRewriter {
  private final SymbolResolver symbols;
  private final Function<EfxLexer, EfxParser> parserFactory;

  public EfxReferenceRewriter(SymbolResolver symbols, Function<EfxLexer, EfxParser> parserFactory) {
    this.symbols = symbols;
    this.parserFactory = parserFactory;
  }

  /** Convert a complete single expression, preserving the text outside the replaced reference. */
  public String rewrite(String source, Notation notation) {
    return this.rewrite(source, notation, Pass.REFERENCES);
  }

  /** Also simplify predicates where possible. This can change the generated script. */
  public String simplify(String source, Notation notation) {
    return this.rewrite(source, notation, Pass.SIMPLIFY);
  }

  private String rewrite(String source, Notation notation, Pass pass) {
    var input = new CombinedText(source, new LineMap());
    var lexer = new EfxErrorReportingLexer(input);
    var parser = this.parserFactory.apply(lexer);
    var single = parser.singleExpression();
    if (lexer.getNumberOfSyntaxErrors() > 0 || parser.getNumberOfSyntaxErrors() > 0) {
      return source;
    }

    var edits = new SourceEdits(source, input, parser.getTokenStream());
    var typeFilterEdits = pass == Pass.SIMPLIFY ? new SourceEdits(source, input, parser.getTokenStream()) : null;
    var scopes = new EfxReferenceResolver(this.symbols);
    var references = new ScopedReferenceRewriter(this.symbols, scopes, edits, notation, pass != Pass.REFERENCES);
    ParseTreeWalker.DEFAULT.walk(new EfxBaseListener() {
      // Standalone rewriting does not run the expression translator. Resolve the
      // attribute before rewriting its subject, including selections such as F[at 1]@a.
      @Override
      public void enterAttributeReference(EfxParser.AttributeReferenceContext ctx) {
        scopes.attributeField(ctx);
      }

      @Override
      public void enterLinkedFieldReference(EfxParser.LinkedFieldReferenceContext ctx) {
        if (ctx.attribute() != null) {
          scopes.fieldBeforeLink(ctx);
        }
      }

      @Override
      public void enterEveryRule(ParserRuleContext ctx) {
        if (pass == Pass.AFTER_TYPE_FILTER && ctx instanceof EfxParser.QualifierContext qualifier
            && qualifier.filter() instanceof EfxParser.TypeFilterContext type) {
          EfxReferenceResolver.resolveTypeFilter(scopes.subjectOf(qualifier), type, scopes.resolver());
        }
        if (typeFilterEdits != null && ctx instanceof EfxParser.PredicateFilterContext filter) {
          EntityTypePredicate.rewriteMembership(filter.predicate, () -> {
            var binding = scopes.findEnclosing(filter.predicate, null);
            return binding == null ? null : binding.selection();
          }, scopes, typeFilterEdits, variable -> false);
        }
        references.rewrite(ctx);
      }
    }, single);
    return EntityTypePredicate.apply(edits, typeFilterEdits, normalised -> this.rewrite(normalised, notation, Pass.AFTER_TYPE_FILTER));
  }

}
