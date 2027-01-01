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
import org.antlr.v4.runtime.LexerNoViableAltException;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;

import eu.europa.ted.efx.sdk2.EfxLexer;

/**
 * The EFX-2 lexer, which words its errors as {@link EfxErrorStrategy} words those of the parser:
 * "Syntax error: unexpected character '¤'." for a character that starts no token, and "Syntax
 * error: unexpected end of line in text literal." for a token it cannot finish. It counts the
 * errors it reports, as a parser does.
 */
public class EfxErrorReportingLexer extends EfxLexer {

    private int syntaxErrors = 0;

    // The type of the token emitted last, which tells what a character that starts no token follows.
    private int previousTokenType = Token.INVALID_TYPE;

    public EfxErrorReportingLexer(final CharStream input) {
        super(input);
    }

    /**
     * @return the number of syntax errors this lexer has reported since it was created or last
     *         reset, as {@link org.antlr.v4.runtime.Parser#getNumberOfSyntaxErrors()} gives those
     *         of a parser
     */
    public int getNumberOfSyntaxErrors() {
        return this.syntaxErrors;
    }

    @Override
    public void reset() {
        super.reset();
        this.syntaxErrors = 0;
        this.previousTokenType = Token.INVALID_TYPE;
    }

    @Override
    public void emit(final Token token) {
        super.emit(token);
        // EXPRESSION is shared with standalone expressions and rules, where comments are legal.
        if (token.getType() == Comment && this._modeStack.contains(TEMPLATE)) {
            this.report(token, "comments are not allowed inside expression or label blocks.");
        }
        this.previousTokenType = token.getType();
    }

    private void report(Token token, String message) {
        this.syntaxErrors++;
        this.getErrorListenerDispatch().syntaxError(this, token, token.getLine(),
                token.getCharPositionInLine(), "Syntax error: " + message, null);
    }

    @Override
    public int popMode() {
        // Leave an unmatched closing token for the parser to diagnose, even in a fragment
        // whose caller entered EXPRESSION directly with mode(EXPRESSION).
        return this._modeStack.isEmpty() ? this._mode : super.popMode();
    }

    /** After a missing name, let the enclosing expression consume its closing delimiter.
     * Discarding it in identifier mode would lose the end of the enclosing label. */
    @Override
    public void recover(LexerNoViableAltException error) {
        int next = this._input.LA(1);
        if (this._mode == IDENTIFIER && !this._modeStack.isEmpty()
                && this._modeStack.peek() == EXPRESSION && (next == '}' || next == ']' || next == ')')) {
            this.popMode();
            return;
        }
        super.recover(error);
    }

    @Override
    public void notifyListeners(final LexerNoViableAltException e) {
        this.syntaxErrors++;
        final String read = this._input
                .getText(Interval.of(this._tokenStartCharIndex, this._input.index() - 1));
        this.getErrorListenerDispatch().syntaxError(this, null, this._tokenStartLine,
                this._tokenStartCharPositionInLine,
                EfxErrorStrategy.unreadable(read, this._input.LA(1), this._mode,
                        this.previousTokenType),
                e);
    }
}
