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
package eu.europa.ted.efx.parser;

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.BailErrorStrategy;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.ParseCancellationException;

import eu.europa.ted.efx.exceptions.InvalidUsageException;
import eu.europa.ted.efx.model.CombinedText;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser;

/** Reads a complete symbolic asset ID with the same reference grammar used outside templates. */
public final class SymbolicAssetIdParser {
  private SymbolicAssetIdParser() {}

  /**
   * Only the compiler knows whether a literal label part names an SDK definition.
   * Keep source coordinates for diagnostics, including those in included templates.
   * A malformed ID must never be repaired into a different reference.
   */
  public static EfxParser.SymbolicAssetIdContext parse(Token id) {
    CharStream input = id.getInputStream() instanceof CombinedText source
        ? new CombinedText(id.getText(), source.getLineMap())
        : CharStreams.fromString(id.getText());
    var lexer = new EfxErrorReportingLexer(input);
    lexer.pushMode(EfxLexer.EXPRESSION);
    lexer.setLine(id.getLine());
    lexer.setCharPositionInLine(id.getCharPositionInLine());
    lexer.removeErrorListeners();
    var tokens = new CommonTokenStream(lexer);
    tokens.fill();
    // Comments are hidden in expression mode. A symbolic asset ID must account for every character.
    if (lexer.getNumberOfSyntaxErrors() != 0
        || tokens.getTokens().stream().anyMatch(t -> t.getChannel() != Token.DEFAULT_CHANNEL)) {
      throw InvalidUsageException.invalidSymbolicAssetId(id);
    }
    var parser = new EfxParser(tokens);
    parser.removeErrorListeners();
    parser.setErrorHandler(new BailErrorStrategy());
    try {
      return parser.symbolicAssetId();
    } catch (ParseCancellationException e) {
      throw InvalidUsageException.invalidSymbolicAssetId(id);
    }
  }
}
