/*
 * Copyright 2022 European Union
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
package eu.europa.ted.efx.sdk2;

import static eu.europa.ted.efx.model.constructs.Parameter.Impl.parameter;

import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedList;
import java.util.function.Function;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.exceptions.InvalidArgumentException;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.interfaces.EfxExpressionTranslator;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.ParsedEntity;
import eu.europa.ted.efx.model.constructs.ParameterType;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.TypedExpression;
import eu.europa.ted.efx.model.identifiers.ParsedParameter;
import eu.europa.ted.efx.sdk2.EfxParser.ParameterDeclarationContext;
import eu.europa.ted.efx.sdk2.EfxParser.ParameterValueContext;
import eu.europa.ted.efx.sdk2.EfxParser.QualifiedReferenceContext;
import eu.europa.ted.efx.sdk2.EfxParser.SingleExpressionContext;
import eu.europa.ted.efx.model.constructs.Clause;
import eu.europa.ted.efx.parser.EfxErrorReportingLexer;
import eu.europa.ted.efx.translation.Translation;
import eu.europa.ted.efx.translation.TranslatorListener;
import eu.europa.ted.efx.translation.EfxExpressionVisitor;

/**
 * The goal of the EfxExpressionTranslator is to take an EFX expression and translate it to a
 * target scripting language.
 *
 * <p>The target language syntax is not hardcoded into the translator so that this class can be
 * reused to translate to several different languages. Instead a {@link ScriptGenerator} interface
 * is used to provide specifics on the syntax of the target scripting language.</p>
 *
 * <p>Apart from writing expressions that can be translated and evaluated in a target scripting
 * language (e.g. XPath/XQuery, JavaScript etc.), EFX also allows the definition of templates that
 * can be translated to a target template markup language (e.g. XSLT, Thymeleaf etc.). The
 * {@link EfxExpressionTranslatorV2} only focuses on EFX expressions. To translate EFX templates you
 * need to use the {@link EfxTemplateTranslatorV2}.</p>
 *
 * <p>This translator handles what a single expression declares around its expression: the context
 * it is evaluated in and its parameters. The expression itself, or the selection, is translated by
 * an {@link EfxExpressionVisitor}.</p>
 */
@SdkComponent(versions = {"2"}, componentType = SdkComponentType.EFX_EXPRESSION_TRANSLATOR)
public class EfxExpressionTranslatorV2 extends TranslatorListener
    implements EfxExpressionTranslator {

  /** The expression after {@code COMPUTE}, as a type error names it. */
  private static final Clause COMPUTE = Clause.ofValueAsGiven(Clause.describe("COMPUTE"),
      "expression");

  /**
   * Creates the visitor that translates the expression, for each translation.
   */
  private final Function<Translation, EfxExpressionVisitor> visitors;

  /**
   * The values of the declared parameters, in the order of their declarations, for the translation
   * in progress.
   */
  private Deque<String> expressionArguments;

  protected EfxExpressionTranslatorV2() {
    this(null, null, null);
  }

  public EfxExpressionTranslatorV2(final SymbolResolver symbolResolver,
      final ScriptGenerator scriptGenerator, final BaseErrorListener errorListener) {
    this(symbolResolver, scriptGenerator, errorListener, EfxExpressionVisitor::new);
  }

  /**
   * Creates a translator of single expressions whose expressions are translated by visitors of a
   * subclass of {@link EfxExpressionVisitor}, such as the template translator's.
   *
   * @param visitors creates the visitor that translates the expression, for each translation
   */
  EfxExpressionTranslatorV2(final SymbolResolver symbolResolver,
      final ScriptGenerator scriptGenerator, final BaseErrorListener errorListener,
      final Function<Translation, EfxExpressionVisitor> visitors) {
    super(symbolResolver, scriptGenerator, errorListener);
    this.visitors = visitors;
  }

  @Override
  protected EfxExpressionVisitor visitorOf(final Translation translation) {
    return this.visitors.apply(translation);
  }

  @Override
  public String translateExpression(final String expression, final String... arguments) {
    var compiled = this.compile(expression, arguments);
    return compiled.render(this.translation.script());
  }

  /** The body is read in the scope of one occurrence. The generator combines it with the complete context path. */
  record StandaloneExpression(PathExpression context, TypedExpression body, boolean selector) implements ParsedEntity {
    String render(ScriptGenerator script) {
      // A non-throwing listener can leave an empty expression after a parameter error.
      if (body.getScript().isEmpty()) {
        return "";
      }
      return selector ? script.composeSelection(context, (PathExpression) body)
          : script.composeComputation(context, body);
    }
  }

  StandaloneExpression compile(final String expression, final String... arguments) {
    final SingleExpressionContext tree =
        this.parserOf(CharStreams.fromString(expression)).singleExpression();

    this.expressionArguments = new LinkedList<>(Arrays.asList(arguments));
    this.translate(tree);

    return this.translation.stack().pop(StandaloneExpression.class);
  }

  /**
   * Translates the value passed for a parameter of the expression. The value is translated in a
   * translation of its own, which {@link Translation#next} gives, so that the declarations and
   * contexts of the expression are not visible in it. The value is a literal written on its own,
   * so its lexer starts in expression mode.
   *
   * <p>The value must have the type of the parameter. A single value is also accepted for a list
   * parameter, as a list of one value; a list is not accepted for a parameter that takes a single
   * value.</p>
   *
   * @param declaration the declaration of the parameter, where an error is placed
   * @param parameterName the name of the parameter
   * @param parameterValue the value passed, as EFX
   * @param parameterType the expression class of the parameter
   * @return the translated value, or an empty value if the value has a syntax error, which an
   *         error listener that does not throw has been told of
   * @throws TypeMismatchException if the value does not have the type of the parameter
   */
  private <T extends TypedExpression> T translateArgument(
      final ParameterDeclarationContext declaration, final String parameterName,
      final String parameterValue, final Class<T> parameterType) {
    final EfxErrorReportingLexer lexer =
        new EfxErrorReportingLexer(CharStreams.fromString(parameterValue));
    lexer.pushMode(EfxLexer.EXPRESSION);
    final EfxParser parser = this.parserOf(lexer);
    final ParameterValueContext value = parser.parameterValue();
    if (lexer.getNumberOfSyntaxErrors() > 0 || parser.getNumberOfSyntaxErrors() > 0) {
      return Expression.empty(parameterType);
    }
    final EfxExpressionVisitor visitor =
        new EfxExpressionVisitor(this.translation.next());
    return visitor.valueOf(visitor.visit(value).value(),
        Clause.of("Parameter '" + declaration.typeDeclaration().getText() + ":$" + parameterName
            + "'", parameter("value", ParameterType.of(parameterType))),
        declaration).at(0, parameterType);
  }

  // #region Single expression ------------------------------------------------

  @Override
  public void exitSingleExpression(SingleExpressionContext ctx) {
    // The parameter declarations have already been visited, including parameters
    // used as a position or key in the header itself.
    Context context = this.expressions.contextOf(ctx.context);
    this.translation.efxContext().push(context);
    try {
      var body = ctx.selection == null
          ? this.expressions.valueOf(ctx.expression(), COMPUTE).at(0, TypedExpression.class)
          : this.selection(ctx.selection);
      this.translation.stack().push(new StandaloneExpression(context.relativePath(), body, ctx.selection != null));
    } finally {
      this.translation.efxContext().pop();
    }
  }

  /**
   * A selector yields the reference itself rather than its value: the value step that every other
   * reference position applies is deliberately not composed here. The path is otherwise resolved
   * exactly as it would be in an expression, relative to the declared context unless the author
   * wrote it as an absolute reference.
   */
  private PathExpression selection(final QualifiedReferenceContext selection) {
    if (selection.reference().attributeReference() != null && selection.qualifier().isEmpty()) {
      // SELECT can read an attribute without a corresponding SDK field.
      return (PathExpression) this.expressions.visit(selection).expression();
    }
    return this.expressions.contextOf(selection).relativePath();
  }

  // #endregion Single expression ---------------------------------------------

  // #region Parameter Declarations -------------------------------------------

  /**
   * Declares a parameter of the single expression, whose value is the next argument passed to
   * {@link #translateExpression}. A {@code null} argument is no value, as a missing one is.
   */
  @Override
  public void exitParameterDeclaration(final ParameterDeclarationContext ctx) {
    final String parameterName = ctx.parameterName.getText();
    final Class<? extends TypedExpression> parameterType =
        EfxExpressionVisitor.typeOf(ctx.typeDeclaration());
    final String parameterValue = this.expressionArguments.poll();
    if (parameterValue == null) {
      throw InvalidArgumentException.missingArgument(ctx, ParsedParameter.describe(parameterName));
    }

    final ParsedParameter parameter = new ParsedParameter(parameterName,
        this.translateArgument(ctx, parameterName, parameterValue, parameterType));
    this.translation.stack().declareIdentifier(parameter);
  }

  // #endregion Parameter Declarations ----------------------------------------
}
