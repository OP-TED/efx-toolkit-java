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
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeListener;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.antlr.v4.runtime.tree.RuleNode;

import eu.europa.ted.efx.exceptions.EfxCompilationException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.includes.FileSystemIncludedFileResolver;
import eu.europa.ted.efx.includes.IncludeProcessor;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.expressions.TypedExpression;
import eu.europa.ted.efx.model.identifiers.ParsedParameter;
import eu.europa.ted.efx.model.identifiers.ParsedParameters;
import eu.europa.ted.efx.model.identifiers.Variable;
import eu.europa.ted.efx.parser.EfxErrorReportingLexer;
import eu.europa.ted.efx.parser.EfxErrorStrategy;
import eu.europa.ted.efx.sdk2.EfxBaseListener;
import eu.europa.ted.efx.sdk2.EfxLexer;
import eu.europa.ted.efx.sdk2.EfxParser.ContextVariableInitializerContext;
import eu.europa.ted.efx.sdk2.EfxParser.ExpressionContext;
import eu.europa.ted.efx.sdk2.EfxParser.IncludeDirectiveContext;
import eu.europa.ted.efx.sdk2.EfxParser.ParameterDeclarationContext;
import eu.europa.ted.efx.sdk2.EfxParser.QualifiedReferenceContext;
import eu.europa.ted.efx.sdk2.EfxParser.SingleExpressionContext;
import eu.europa.ted.efx.sdk2.EfxParser;

/**
 * The listener that the translators of SDK 2 share. It listens to the rules of a file that are not
 * expressions, and asks an {@link EfxExpressionVisitor} for each expression, field context and
 * node context they hold.
 *
 * Each translation walks its parse tree with a new {@link Translation} and a new
 * visitor, so that the declarations and contexts of one translation are not visible in the
 * next.
 */
public abstract class TranslatorListener extends EfxBaseListener {

  /**
   * Listens to the syntax errors of the lexer and the parser, instead of their own listeners, if it
   * is not {@code null}.
   */
  protected final BaseErrorListener errorListener;

  /**
   * The state of the translation in progress: the symbols, the script generator, the call stack
   * and the contexts. Each translation starts with the {@link Translation#next next} one.
   */
  protected Translation translation;

  /**
   * Translates the expressions, field contexts and node contexts of the file.
   */
  protected EfxExpressionVisitor expressions;

  protected TranslatorListener(final SymbolResolver symbols, final ScriptGenerator script,
      final BaseErrorListener errorListener) {
    this.errorListener = errorListener;
    this.translation = new Translation(symbols, script, this::parseSdkExpression);
  }

  /**
   * @param translation the state of a translation
   * @return the visitor that translates the expressions of the translation
   */
  protected abstract EfxExpressionVisitor visitorOf(Translation translation);

  /**
   * Parses a single expression that the SDK gives, such as the withholding condition of a field.
   * Its syntax errors are mistakes in the SDK, not in the text being translated, so they are not
   * reported to the error listener: the first one stops the parsing.
   *
   * @param text the single expression, as the SDK writes it
   * @return its parse tree
   * @throws ParseCancellationException at the first syntax error of the text
   */
  private SingleExpressionContext parseSdkExpression(final String text) {
    final EfxLexer lexer = new EfxErrorReportingLexer(CharStreams.fromString(text));
    final EfxParser parser = this.parserOf(lexer);
    lexer.removeErrorListeners();
    lexer.addErrorListener(ThrowingErrorListener.INSTANCE);
    parser.removeErrorListeners();
    parser.addErrorListener(ThrowingErrorListener.INSTANCE);
    return parser.singleExpression();
  }

  /**
   * @param input the text to parse
   * @return a parser of the text, which reports its syntax errors, and those of its lexer, to the
   *         error listener
   */
  protected EfxParser parserOf(final CharStream input) {
    return this.parserOf(new EfxErrorReportingLexer(input));
  }

  /**
   * @param lexer the lexer of the text to parse, in the mode the text starts in
   * @return a parser of the text, which reports its syntax errors, and those of its lexer, to the
   *         error listener
   */
  protected EfxParser parserOf(final EfxLexer lexer) {
    return parserOf(lexer, this.errorListener);
  }

  public static EfxParser parserOf(final EfxLexer lexer, final BaseErrorListener errorListener) {
    final EfxParser parser = new EfxParser(new CommonTokenStream(lexer));
    parser.setErrorHandler(new EfxErrorStrategy());

    if (errorListener != null) {
      lexer.removeErrorListeners();
      lexer.addErrorListener(errorListener);
      parser.removeErrorListeners();
      parser.addErrorListener(errorListener);
    }
    return parser;
  }

  /**
   * Translates a parse tree: walks it with a new translation state, without entering the
   * expressions, field contexts and node contexts, which the visitor translates.
   *
   * @param tree the parse tree of the file
   */
  protected void translate(final ParseTree tree) {
    this.startTranslation();
    this.walk(tree);
  }

  final void startTranslation() {
    this.translation = this.translation.next();
    this.expressions = this.visitorOf(this.translation);
  }

  protected void walk(final ParseTree tree) {
    new ExpressionSkippingWalker().walk(this, tree);
  }

  protected static TranslatorOptions fileOptions(Path pathname, TranslatorOptions options) throws IOException {
    if (options.getIncludedFileResolver() == null) {
      Path baseDir = pathname.toAbsolutePath().getParent();
      return TranslatorOptions.withResolver(options, new FileSystemIncludedFileResolver(baseDir));
    }
    return options;
  }

  @Override
  public void enterEveryRule(final ParserRuleContext ctx) {
    this.translation.stack().pushParserContext(ctx);
  }

  @Override
  public void exitEveryRule(final ParserRuleContext ctx) {
    this.translation.stack().popParserContext();
  }

  /**
   * Guard: throws if an {@code #include} directive survived into the parse tree, meaning the
   * {@link IncludeProcessor} did not resolve it.
   */
  @Override
  public void exitIncludeDirective(final IncludeDirectiveContext ctx) {
    final String path =
        ctx.IncludePath() != null ? ctx.IncludePath().getText().trim() : "<unknown>";
    throw TranslatorConfigurationException.unresolvedIncludeDirective(path);
  }

  // #region Parameter Declarations -------------------------------------------

  /**
   * Declares a parameter of a template, a function or an API function, which its body reads by
   * reference.
   */
  @Override
  public void exitParameterDeclaration(final ParameterDeclarationContext ctx) {
    final String parameterName = ctx.parameterName.getText();
    final ParsedParameter parameter = new ParsedParameter(parameterName,
        this.translation.script().composeParameterReference(parameterName,
            EfxExpressionVisitor.typeOf(ctx.typeDeclaration())));
    this.translation.stack().declareIdentifier(parameter);
    this.translation.stack().peek(ParsedParameters.class).add(parameter);
  }

  // #endregion Parameter Declarations ----------------------------------------

  // #region Context Declarations ---------------------------------------------

  /**
   * Declares the context of a field or a node, with its predicates.
   *
   * @param declared the context, as the visitor translates it
   * @param contextVariable the variable the context is assigned to, or {@code null}
   */
  protected void exitContextDeclaration(final Context declared, final Variable contextVariable) {
    var context = declared.withPaths(declared.relativePath(), declared.relativePath(), contextVariable);
    this.declareContext(this.expressions.declaredAt(context, this.expressions.declarationOf(declared)), contextVariable);
  }

  /**
   * Switches to a context, and declares the variable it is assigned to, if any.
   *
   * @param context the context
   * @param contextVariable the variable the context is assigned to, or {@code null}
   */
  protected void declareContext(final Context context, final Variable contextVariable) {
    this.translation.efxContext().push(context);
    if (contextVariable != null) {
      this.expressions.declareContextVariable(contextVariable, context);
    }
  }

  /**
   * @param ctx the initializer of a context variable, or {@code null}
   * @param context the selected field or node whose occurrence the variable holds
   * @return the variable, which holds one element of the context, or {@code null} if there is no
   *         initializer
   */
  protected Variable getContextVariable(final ContextVariableInitializerContext ctx,
      final Context context) {
    if (ctx == null) {
      return null;
    }

    return this.contextVariable(ctx.variableName.getText(), context);
  }

  protected Variable contextVariable(String variableName, Context context) {
    final Class<? extends TypedExpression> variableType = context.relativePath().asScalar().getClass();
    // The loop has already selected this occurrence, including any lookup or predicates.
    var symbol = context.symbol();
    var self = context.isFieldContext() ? this.translation.symbols().getRelativePathOfField(symbol, symbol)
        : this.translation.symbols().getRelativePathOfNode(symbol, symbol);

    return new Variable(variableName,
        this.translation.script().composeVariableDeclaration(variableName, variableType),
        self.asScalar(),
        this.translation.script().composeVariableReference(variableName, variableType));
  }

  // #endregion Context Declarations ------------------------------------------

  /**
   * Walks a parse tree as {@link ParseTreeWalker} does, skipping expressions and references
   * translated by {@link EfxExpressionVisitor}. The enclosing listener asks the visitor for them.
   *
   * An error that a listener method raises with no position of its own is placed at the rule the
   * method was called for, as the visitor places the errors raised under the nodes it visits.
   */
  private static final class ExpressionSkippingWalker extends ParseTreeWalker {

    @Override
    public void walk(final ParseTreeListener listener, final ParseTree tree) {
      if (tree instanceof ExpressionContext || tree instanceof QualifiedReferenceContext) {
        return;
      }
      super.walk(listener, tree);
    }

    @Override
    protected void enterRule(final ParseTreeListener listener, final RuleNode rule) {
      try {
        super.enterRule(listener, rule);
      } catch (final EfxCompilationException e) {
        throw e.at((ParserRuleContext) rule.getRuleContext());
      }
    }

    @Override
    protected void exitRule(final ParseTreeListener listener, final RuleNode rule) {
      try {
        super.exitRule(listener, rule);
      } catch (final EfxCompilationException e) {
        throw e.at((ParserRuleContext) rule.getRuleContext());
      }
    }
  }
}
