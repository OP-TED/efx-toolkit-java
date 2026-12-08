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
package eu.europa.ted.efx.sdk1;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.apache.commons.lang3.StringUtils;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.efx.exceptions.InvalidArgumentException;
import eu.europa.ted.efx.exceptions.InvalidIdentifierException;
import eu.europa.ted.efx.exceptions.TypeMismatchException;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.interfaces.EfxExpressionTranslator;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TypeChecker;
import eu.europa.ted.efx.model.CallStack;
import eu.europa.ted.efx.model.Context;
import eu.europa.ted.efx.model.Context.FieldContext;
import eu.europa.ted.efx.model.Context.NodeContext;
import eu.europa.ted.efx.model.ContextStack;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.TypedExpression;
import eu.europa.ted.efx.model.expressions.iteration.IteratorExpression;
import eu.europa.ted.efx.model.expressions.iteration.IteratorListExpression;
import eu.europa.ted.efx.model.expressions.scalar.BooleanExpression;
import eu.europa.ted.efx.model.expressions.scalar.DateExpression;
import eu.europa.ted.efx.model.expressions.scalar.DurationExpression;
import eu.europa.ted.efx.model.expressions.scalar.NodePath;
import eu.europa.ted.efx.model.expressions.scalar.NumericExpression;
import eu.europa.ted.efx.model.expressions.scalar.ScalarExpression;
import eu.europa.ted.efx.model.expressions.scalar.ScalarPath;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringPath;
import eu.europa.ted.efx.model.expressions.scalar.TimeExpression;
import eu.europa.ted.efx.model.expressions.sequence.BooleanSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DateSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DurationSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.NumericSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.SequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.StringSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.TimeSequenceExpression;
import eu.europa.ted.efx.model.types.EfxDataType;
import eu.europa.ted.efx.model.types.EfxTypeLattice;
import eu.europa.ted.efx.model.types.FieldTypes;
import eu.europa.ted.efx.model.identifiers.ParsedParameter;
import eu.europa.ted.efx.model.identifiers.Variable;
import eu.europa.ted.efx.sdk1.EfxParser.*;

/**
 * The the goal of the EfxExpressionTranslator is to take an EFX expression and translate it to a
 * target scripting language.
 * 
 * The target language syntax is not hardcoded into the translator so that this class can be reused
 * to translate to several different languages. Instead a {@link ScriptGenerator} interface is used
 * to provide specifics on the syntax of the target scripting language.
 * 
 * Apart from writing expressions that can be translated and evaluated in a target scripting
 * language (e.g. XPath/XQuery, JavaScript etc.), EFX also allows the definition of templates that
 * can be translated to a target template markup language (e.g. XSLT, Thymeleaf etc.). The
 * {@link EfxExpressionTranslatorV1} only focuses on EFX expressions. To translate EFX templates you
 * need to use the {@link EfxTemplateTranslatorV1} which derives from this class.
 */
@SdkComponent(versions = {"1"}, componentType = SdkComponentType.EFX_EXPRESSION_TRANSLATOR)
public class EfxExpressionTranslatorV1 extends EfxBaseListener
    implements EfxExpressionTranslator {

  private static final String NOT_MODIFIER =
      EfxLexer.VOCABULARY.getLiteralName(EfxLexer.Not).replaceAll("^'|'$", "");

  private static final String BEGIN_EXPRESSION_BLOCK = "{";
  private static final String END_EXPRESSION_BLOCK = "}";

  /**
   * The stack is used by the methods of this listener to pass data to each other as the parse tree
   * is being walked.
   */
  protected CallStack stack = new CallStack(TypeChecker.V1);

  /**
   * The context stack is used to keep track of context switching in nested expressions.
   */
  protected ContextStack efxContext;

  /**
   * Symbols are the field identifiers and node identifiers. The symbols map is used to resolve them
   * to their location in the data source (typically their XPath).
   */
  protected SymbolResolver symbols;

  protected BaseErrorListener errorListener;

  /**
   * The ScriptGenerator is called to determine the target language syntax whenever needed.
   */
  protected ScriptGenerator script;

  private LinkedList<String> expressionParameters = new LinkedList<>();

  protected EfxExpressionTranslatorV1() {}

  public EfxExpressionTranslatorV1(final SymbolResolver symbolResolver,
      final ScriptGenerator scriptGenerator, final BaseErrorListener errorListener) {
    this.symbols = symbolResolver;
    this.script = scriptGenerator;
    this.errorListener = errorListener;

    this.efxContext = new ContextStack(symbols);
  }

  @Override
  public void enterEveryRule(final ParserRuleContext ctx) {
    this.stack.pushParserContext(ctx);
  }

  @Override
  public void exitEveryRule(final ParserRuleContext ctx) {
    this.stack.popParserContext();
  }

  /**
   * Starts a translation with no declarations, no context and no parameter values, so that nothing
   * of an earlier translation, finished or failed, stays in it.
   */
  void startTranslation() {
    this.stack = new CallStack(TypeChecker.V1);
    this.efxContext = new ContextStack(this.symbols);
    this.expressionParameters.clear();
  }

  @Override
  public String translateExpression(final String expression, final String... parameters) {
    this.startTranslation();
    this.expressionParameters.addAll(Arrays.asList(parameters));

    final EfxLexer lexer =
        new EfxLexer(CharStreams.fromString(expression));
    final CommonTokenStream tokens = new CommonTokenStream(lexer);
    final EfxParser parser = new EfxParser(tokens);

    if (errorListener != null) {
      lexer.removeErrorListeners();
      lexer.addErrorListener(errorListener);
      parser.removeErrorListeners();
      parser.addErrorListener(errorListener);
    }

    final ParseTree tree = parser.singleExpression();
    final ParseTreeWalker walker = new ParseTreeWalker();

    walker.walk(this, tree);

    return getTranslatedScript();
  }

  private <T extends Expression> T translateParameter(final String parameterValue,
      final Class<T> parameterType) {
    final EfxExpressionTranslatorV1 translator =
        new EfxExpressionTranslatorV1(this.symbols, this.script,
            this.errorListener);

    final EfxLexer lexer =
        new EfxLexer(
            CharStreams.fromString(BEGIN_EXPRESSION_BLOCK + parameterValue + END_EXPRESSION_BLOCK));
    final CommonTokenStream tokens = new CommonTokenStream(lexer);
    final EfxParser parser = new EfxParser(tokens);

    if (errorListener != null) {
      lexer.removeErrorListeners();
      lexer.addErrorListener(errorListener);
      parser.removeErrorListeners();
      parser.addErrorListener(errorListener);
    }

    final ParseTree tree = parser.parameterValue();
    final ParseTreeWalker walker = new ParseTreeWalker();

    walker.walk(translator, tree);

    return translator.stack.empty() ? Expression.empty(parameterType)
        : Expression.from(translator.stack.pop(Expression.class), parameterType);
  }

  /**
   * Used to get the translated target language script, after the walker finished its walk.
   *
   * @return The translated code, trimmed
   */
  private String getTranslatedScript() {
    final StringBuilder sb = new StringBuilder(this.stack.size() * 100);
    while (!this.stack.empty()) {
      sb.insert(0, '\n').insert(0, this.stack.pop(Expression.class).getScript());
    }
    return sb.toString().trim();
  }

  protected static String getFieldId(FieldReferenceContext ctx) {
    if (ctx == null) {
      return null;
    }

    if (ctx.absoluteFieldReference() != null) {
      return getFieldId(ctx.absoluteFieldReference());
    }

    if (ctx.fieldReferenceInOtherNotice() != null) {
      return getFieldId(ctx.fieldReferenceInOtherNotice());
    }
    assert false : "Unexpected context type for field reference: " + ctx.getClass().getSimpleName();
    return null;
  }

  protected static String getFieldId(AbsoluteFieldReferenceContext ctx) {
    if (ctx == null) {
      return null;
    }
    return ctx.reference.reference.simpleFieldReference().FieldId().getText();
    }

  protected static String getFieldId(FieldReferenceInOtherNoticeContext ctx) {
    if (ctx == null) {
      return null;
    }
    return ctx.reference.reference.reference.reference.reference.simpleFieldReference().FieldId().getText();
    }

  protected static String getFieldId(FieldContextContext ctx) {
    if (ctx == null) {
      return null;
    }

    if (ctx.absoluteFieldReference() != null) {
      return getFieldId(ctx.absoluteFieldReference());
    }

    if (ctx.fieldReferenceWithPredicate() != null) {
      return getFieldId(ctx.fieldReferenceWithPredicate());
    }

    assert false : "Unexpected context type for field reference: " + ctx.getClass().getSimpleName();
    return null;
  }

  protected static String getFieldId(FieldReferenceWithPredicateContext ctx) {
    if (ctx == null) {
      return null;
    }
    return ctx.fieldReferenceWithAxis().simpleFieldReference().FieldId().getText();
        }

  protected static String getNodeId(NodeReferenceContext ctx) {
    if (ctx == null) {
      return null;
      }

    if (ctx.absoluteNodeReference() != null) {
      return getNodeId(ctx.absoluteNodeReference().nodeReferenceWithPredicate());
    }

    if (ctx.nodeReferenceInOtherNotice() != null) {
      return getNodeId(ctx.nodeReferenceInOtherNotice().nodeReferenceWithPredicate());
    }

    assert false : "Unexpected context type for node reference: " + ctx.getClass().getSimpleName();
    return null;
  }

  protected static String getNodeId(NodeContextContext ctx) {
    if (ctx == null) {
      return null;
    }

    if (ctx.absoluteNodeReference() != null) {
      return getNodeId(ctx.absoluteNodeReference().nodeReferenceWithPredicate());
    }

    if (ctx.nodeReferenceWithPredicate() != null) {
      return getNodeId(ctx.nodeReferenceWithPredicate());
    }

    assert false : "Unexpected context type for node reference: " + ctx.getClass().getSimpleName();
    return null;
  }

  protected static String getNodeId(NodeReferenceWithPredicateContext ctx) {
    if (ctx == null) {
    return null;
    }
    return ctx.simpleNodeReference().NodeId().getText();
  }

  @Override
  public void enterSingleExpression(SingleExpressionContext ctx) {
    final TerminalNode fieldContext = ctx.FieldId();
    if (fieldContext != null) {
      this.efxContext.pushFieldContext(fieldContext.getText());
    } else {
      final TerminalNode nodeContext = ctx.NodeId();
      if (nodeContext != null) {
        this.efxContext.pushNodeContext(nodeContext.getText());
      }
    }
  }

  @Override
  public void exitSingleExpression(SingleExpressionContext ctx) {
    this.efxContext.pop();
  }

  // #region Boolean expressions ----------------------------------------------

  @Override
  public void exitParenthesizedBooleanExpression(
      ParenthesizedBooleanExpressionContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(BooleanExpression.class), BooleanExpression.class));
  }

  @Override
  public void exitLogicalAndCondition(LogicalAndConditionContext ctx) {
    BooleanExpression right = this.stack.pop(BooleanExpression.class);
    BooleanExpression left = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeLogicalAnd(left, right));
  }

  @Override
  public void exitLogicalOrCondition(LogicalOrConditionContext ctx) {
    BooleanExpression right = this.stack.pop(BooleanExpression.class);
    BooleanExpression left = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeLogicalOr(left, right));
  }

  // #region Boolean expressions - Comparisons --------------------------------

  @Override
  public void exitFieldValueComparison(FieldValueComparisonContext ctx) {
    ScalarExpression right = this.stack.pop(ScalarExpression.class);
    ScalarExpression left = this.stack.pop(ScalarExpression.class);
    if (!left.getClass().isAssignableFrom(right.getClass()) && !right.getClass().isAssignableFrom(left.getClass()) && !left.getDataType().isAssignableFrom(right.getDataType()) && !right.getDataType().isAssignableFrom(left.getDataType()) && !right.getDataType().isAssignableFrom(left.getDataType()) && !left.getDataType().isAssignableFrom(right.getDataType())) {
      throw TypeMismatchException.cannotCompare(ctx, left, right);
    }
    this.stack.push(this.script.composeComparisonOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitStringComparison(StringComparisonContext ctx) {
    StringExpression right = this.stack.pop(StringExpression.class);
    StringExpression left = this.stack.pop(StringExpression.class);
    this.stack.push(this.script.composeComparisonOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitNumericComparison(NumericComparisonContext ctx) {
    NumericExpression right = this.stack.pop(NumericExpression.class);
    NumericExpression left = this.stack.pop(NumericExpression.class);
    this.stack.push(this.script.composeComparisonOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitBooleanComparison(BooleanComparisonContext ctx) {
    BooleanExpression right = this.stack.pop(BooleanExpression.class);
    BooleanExpression left = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeComparisonOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitDateComparison(DateComparisonContext ctx) {
    DateExpression right = this.stack.pop(DateExpression.class);
    DateExpression left = this.stack.pop(DateExpression.class);
    this.stack.push(this.script.composeComparisonOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitTimeComparison(TimeComparisonContext ctx) {
    TimeExpression right = this.stack.pop(TimeExpression.class);
    TimeExpression left = this.stack.pop(TimeExpression.class);
    this.stack.push(this.script.composeComparisonOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitDurationComparison(DurationComparisonContext ctx) {
    DurationExpression right = this.stack.pop(DurationExpression.class);
    DurationExpression left = this.stack.pop(DurationExpression.class);
    this.stack.push(this.script.composeComparisonOperation(left, ctx.operator.getText(), right));
  }

  // #endregion Boolean expressions - Comparisons -----------------------------

  // #region Boolean expressions - Conditions --------------------------------

  @Override
  public void exitEmptinessCondition(EmptinessConditionContext ctx) {
    StringExpression expression = this.stack.pop(StringExpression.class);
    String operator = ctx.modifier != null && ctx.modifier.getText().equals(NOT_MODIFIER) ? "!=" : "==";
    this.stack.push(this.script.composeComparisonOperation(expression, operator,
        this.script.getStringLiteralFromUnquotedString("")));
  }

  @Override
  public void exitPresenceCondition(PresenceConditionContext ctx) {
    PathExpression reference = this.stack.pop(PathExpression.class);
    if (ctx.modifier != null && ctx.modifier.getText().equals(NOT_MODIFIER)) {
      this.stack.push(this.script.composeLogicalNot(this.script.composeExistsCondition(reference)));
    } else {
      this.stack.push(this.script.composeExistsCondition(reference));
    }
  }

  @Override
  public void exitUniqueValueCondition(UniqueValueConditionContext ctx) {
    PathExpression haystack = this.stack.pop(PathExpression.class);
    PathExpression needle = this.stack.pop(haystack.getClass());

    if (ctx.modifier != null && ctx.modifier.getText().equals(NOT_MODIFIER)) {
      this.stack.push(
          this.script.composeLogicalNot(this.script.composeUniqueValueCondition(needle, haystack)));
    } else {
      this.stack.push(this.script.composeUniqueValueCondition(needle, haystack));
    }
  }

  @Override
  public void exitLikePatternCondition(LikePatternConditionContext ctx) {
    StringExpression expression = this.stack.pop(StringExpression.class);
    BooleanExpression condition = this.script.composePatternMatchCondition(expression, ctx.pattern.getText());
    if (ctx.modifier != null && ctx.modifier.getText().equals(NOT_MODIFIER)) {
      condition = this.script.composeLogicalNot(condition);
    }
    this.stack.push(condition);
  }

  // #endregion Boolean expressions - Conditions ------------------------------

  // #region Boolean expressions - List membership conditions -----------------

  @Override
  public void exitStringInListCondition(StringInListConditionContext ctx) {
    this.exitInListCondition(ctx.modifier, StringExpression.class, StringSequenceExpression.class);
  }

  @Override
  public void exitBooleanInListCondition(BooleanInListConditionContext ctx) {
    this.exitInListCondition(ctx.modifier, BooleanExpression.class, BooleanSequenceExpression.class);
  }

  @Override
  public void exitNumberInListCondition(NumberInListConditionContext ctx) {
    this.exitInListCondition(ctx.modifier, NumericExpression.class, NumericSequenceExpression.class);
  }

  @Override
  public void exitDateInListCondition(DateInListConditionContext ctx) {
    this.exitInListCondition(ctx.modifier, DateExpression.class, DateSequenceExpression.class);
  }

  @Override
  public void exitTimeInListCondition(TimeInListConditionContext ctx) {
    this.exitInListCondition(ctx.modifier, TimeExpression.class, TimeSequenceExpression.class);
  }

  @Override
  public void exitDurationInListCondition(DurationInListConditionContext ctx) {
    this.exitInListCondition(ctx.modifier, DurationExpression.class, DurationSequenceExpression.class);
  }

  private void exitInListCondition(
      Token modifier, Class<? extends ScalarExpression> expressionType, Class<? extends SequenceExpression> listType) {
    SequenceExpression list = this.stack.pop(listType);
    ScalarExpression expression = this.stack.pop(expressionType);
    BooleanExpression condition = this.script.composeContainsCondition(expression, list);
    if (modifier != null && modifier.getText().equals(NOT_MODIFIER)) {
      condition = this.script.composeLogicalNot(condition);
    }
    this.stack.push(condition);
  }

  // #endregion Boolean expressions - List membership conditions -----------------

  // #endregion Boolean expressions -------------------------------------------

  // #region Quantified expressions -------------------------------------------

  /**
   * Opens the scope of the variables of the iterators, which closes after the condition.
   */
  @Override
  public void enterQuantifiedExpression(QuantifiedExpressionContext ctx) {
    this.stack.pushStackFrame();
  }

  @Override
  public void exitQuantifiedExpression(QuantifiedExpressionContext ctx) {
    BooleanExpression booleanExpression = this.stack.pop(BooleanExpression.class);
    if (ctx.Every() != null) {
      this.stack.push(this.script.composeAllSatisfy(this.stack.pop(IteratorListExpression.class),
          booleanExpression));
    } else {
      this.stack.push(this.script.composeAnySatisfies(this.stack.pop(IteratorListExpression.class),
          booleanExpression));
    }
    this.stack.popStackFrame();
  }

  // #endregion Quantified expressions ----------------------------------------

  // #region Numeric expressions ----------------------------------------------

  @Override
  public void exitAdditionExpression(AdditionExpressionContext ctx) {
    NumericExpression right = this.stack.pop(NumericExpression.class);
    NumericExpression left = this.stack.pop(NumericExpression.class);
    this.stack.push(this.script.composeNumericOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitMultiplicationExpression(MultiplicationExpressionContext ctx) {
    NumericExpression right = this.stack.pop(NumericExpression.class);
    NumericExpression left = this.stack.pop(NumericExpression.class);
    this.stack.push(this.script.composeNumericOperation(left, ctx.operator.getText(), right));
  }

  @Override
  public void exitParenthesizedNumericExpression(ParenthesizedNumericExpressionContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(NumericExpression.class), NumericExpression.class));
  }

  // #endregion Numeric expressions -------------------------------------------

  // #region Duration Expressions ---------------------------------------------

  @Override
  public void exitDurationAdditionExpression(DurationAdditionExpressionContext ctx) {
    DurationExpression right = this.stack.pop(DurationExpression.class);
    DurationExpression left = this.stack.pop(DurationExpression.class);
    this.stack.push(this.script.composeAddition(left, right));
  }

  @Override
  public void exitDurationSubtractionExpression(DurationSubtractionExpressionContext ctx) {
    DurationExpression right = this.stack.pop(DurationExpression.class);
    DurationExpression left = this.stack.pop(DurationExpression.class);
    this.stack.push(this.script.composeSubtraction(left, right));
  }

  @Override
  public void exitDurationLeftMultiplicationExpression(
      DurationLeftMultiplicationExpressionContext ctx) {
    DurationExpression duration = this.stack.pop(DurationExpression.class);
    NumericExpression number = this.stack.pop(NumericExpression.class);
    this.stack.push(this.script.composeMultiplication(number, duration));
  }

  @Override
  public void exitDurationRightMultiplicationExpression(
      DurationRightMultiplicationExpressionContext ctx) {
    NumericExpression number = this.stack.pop(NumericExpression.class);
    DurationExpression duration = this.stack.pop(DurationExpression.class);
    this.stack.push(this.script.composeMultiplication(number, duration));
  }

  @Override
  public void exitDateSubtractionExpression(DateSubtractionExpressionContext ctx) {
    final DateExpression startDate = this.stack.pop(DateExpression.class);
    final DateExpression endDate = this.stack.pop(DateExpression.class);
    this.stack.push(this.script.composeSubtraction(startDate, endDate));
  }

  @Override
  public void exitCodeList(CodeListContext ctx) {
    if (this.stack.empty()) {
      this.stack.push(this.script.composeList(Collections.emptyList(), StringSequenceExpression.class));
    }
  }

  @Override
  public void exitStringList(StringListContext ctx) {
    this.exitList(ctx.stringExpression().size(), StringExpression.class,
        StringSequenceExpression.class);
  }

  @Override
  public void exitBooleanList(BooleanListContext ctx) {
    this.exitList(ctx.booleanExpression().size(), BooleanExpression.class,
        BooleanSequenceExpression.class);
  }

  @Override
  public void exitNumericList(NumericListContext ctx) {
    this.exitList(ctx.numericExpression().size(), NumericExpression.class,
        NumericSequenceExpression.class);
  }

  @Override
  public void exitDateList(DateListContext ctx) {
    this.exitList(ctx.dateExpression().size(), DateExpression.class, DateSequenceExpression.class);
  }

  @Override
  public void exitTimeList(TimeListContext ctx) {
    this.exitList(ctx.timeExpression().size(), TimeExpression.class, TimeSequenceExpression.class);
  }


  @Override
  public void exitDurationList(DurationListContext ctx) {
    this.exitList(ctx.durationExpression().size(), DurationExpression.class,
        DurationSequenceExpression.class);
  }

  private <T extends ScalarExpression> void exitList(int listSize,
      Class<T> expressionType, Class<? extends SequenceExpression> listType) {
    if (this.stack.empty() || listSize == 0) {
      this.stack.push(this.script.composeList(Collections.emptyList(), listType));
      return;
    }

    List<T> list = new ArrayList<>();
    for (int i = 0; i < listSize; i++) {
      list.add(0, this.stack.pop(expressionType));
    }
    this.stack.push(this.script.composeList(list, listType));
  }

  // #endregion Duration Expressions ------------------------------------------

  // #region Conditional Expressions ------------------------------------------

  @Override
  public void exitUntypedConditionalExpression(UntypedConditionalExpressionContext ctx) {
    var topOfStack = this.stack.peek();
    assert topOfStack instanceof TypedExpression : "Expected a TypedExpression at the top of the stack.";
    final Class<? extends EfxDataType> typeWhenFalse = EfxTypeLattice.toPrimitive(((TypedExpression)topOfStack).getDataType());
    if (typeWhenFalse == EfxDataType.Boolean.class) {
      this.exitConditionalBooleanExpression();
    } else if (typeWhenFalse == EfxDataType.Number.class) {
      this.exitConditionalNumericExpression();
    } else if (typeWhenFalse == EfxDataType.String.class) {
      this.exitConditionalStringExpression();
    } else if (typeWhenFalse == EfxDataType.Date.class) {
      this.exitConditionalDateExpression();
    } else if (typeWhenFalse == EfxDataType.Time.class) {
      this.exitConditionalTimeExpression();
    } else if (typeWhenFalse == EfxDataType.Duration.class) {
      this.exitConditionalDurationExpression();
    } else {
      throw TranslatorConfigurationException.unsupportedTypeInConditional(typeWhenFalse);
    }
  }

  @Override
  public void exitConditionalBooleanExpression(ConditionalBooleanExpressionContext ctx) {
    this.exitConditionalBooleanExpression();
  }

  @Override
  public void exitConditionalNumericExpression(ConditionalNumericExpressionContext ctx) {
    this.exitConditionalNumericExpression();
  }

  @Override
  public void exitConditionalStringExpression(ConditionalStringExpressionContext ctx) {
    this.exitConditionalStringExpression();
  }

  @Override
  public void exitConditionalDateExpression(ConditionalDateExpressionContext ctx) {
    this.exitConditionalDateExpression();
  }

  @Override
  public void exitConditionalTimeExpression(ConditionalTimeExpressionContext ctx) {
    this.exitConditionalTimeExpression();
  }

  @Override
  public void exitConditionalDurationExpression(ConditionalDurationExpressionContext ctx) {
    this.exitConditionalDurationExpression();
  }

  private void exitConditionalBooleanExpression() {
    BooleanExpression whenFalse = this.stack.pop(BooleanExpression.class);
    BooleanExpression whenTrue = this.stack.pop(BooleanExpression.class);
    BooleanExpression condition = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeConditionalExpression(condition, whenTrue, whenFalse,
        BooleanExpression.class));
  }

  private void exitConditionalNumericExpression() {
    NumericExpression whenFalse = this.stack.pop(NumericExpression.class);
    NumericExpression whenTrue = this.stack.pop(NumericExpression.class);
    BooleanExpression condition = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeConditionalExpression(condition, whenTrue, whenFalse,
        NumericExpression.class));
  }

  private void exitConditionalStringExpression() {
    StringExpression whenFalse = this.stack.pop(StringExpression.class);
    StringExpression whenTrue = this.stack.pop(StringExpression.class);
    BooleanExpression condition = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeConditionalExpression(condition, whenTrue, whenFalse,
        StringExpression.class));
  }

  private void exitConditionalDateExpression() {
    DateExpression whenFalse = this.stack.pop(DateExpression.class);
    DateExpression whenTrue = this.stack.pop(DateExpression.class);
    BooleanExpression condition = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeConditionalExpression(condition, whenTrue, whenFalse,
        DateExpression.class));
  }

  private void exitConditionalTimeExpression() {
    TimeExpression whenFalse = this.stack.pop(TimeExpression.class);
    TimeExpression whenTrue = this.stack.pop(TimeExpression.class);
    BooleanExpression condition = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeConditionalExpression(condition, whenTrue, whenFalse,
        TimeExpression.class));
  }

  private void exitConditionalDurationExpression() {
    DurationExpression whenFalse = this.stack.pop(DurationExpression.class);
    DurationExpression whenTrue = this.stack.pop(DurationExpression.class);
    BooleanExpression condition = this.stack.pop(BooleanExpression.class);
    this.stack.push(this.script.composeConditionalExpression(condition, whenTrue, whenFalse,
        DurationExpression.class));
  }

  // #endregion Conditional Expressions ---------------------------------------

  // #region Iterators --------------------------------------------------------

  @Override
  public void exitStringIteratorExpression(StringIteratorExpressionContext ctx) {
    this.exitIteratorExpression(getVariableName(ctx.stringVariableDeclaration()), StringExpression.class, StringSequenceExpression.class);
  }

  @Override
  public void exitBooleanIteratorExpression(BooleanIteratorExpressionContext ctx) {
    this.exitIteratorExpression(getVariableName(ctx.booleanVariableDeclaration()), BooleanExpression.class, BooleanSequenceExpression.class);
  }

  @Override
  public void exitNumericIteratorExpression(NumericIteratorExpressionContext ctx) {
    this.exitIteratorExpression(getVariableName(ctx.numericVariableDeclaration()),  NumericExpression.class, NumericSequenceExpression.class);
  }

  @Override
  public void exitDateIteratorExpression(DateIteratorExpressionContext ctx) {
    this.exitIteratorExpression(getVariableName(ctx.dateVariableDeclaration()), DateExpression.class, DateSequenceExpression.class);
  }

  @Override
  public void exitTimeIteratorExpression(TimeIteratorExpressionContext ctx) {
    this.exitIteratorExpression(getVariableName(ctx.timeVariableDeclaration()), TimeExpression.class, TimeSequenceExpression.class);
  }

  @Override
  public void exitDurationIteratorExpression(DurationIteratorExpressionContext ctx) {
    this.exitIteratorExpression(getVariableName(ctx.durationVariableDeclaration()), DurationExpression.class, DurationSequenceExpression.class);
  }

  @Override
  public void exitContextIteratorExpression(ContextIteratorExpressionContext ctx) {
    PathExpression path = this.stack.pop(PathExpression.class);

    // Iterator variable holds the current item (scalar), not the sequence
    var variableType = path.asScalar().getClass();
    var variableName = getVariableName(ctx.contextVariableDeclaration());
    Variable variable = new Variable(variableName,
        this.script.composeVariableDeclaration(variableName, variableType),
        Expression.empty(variableType),
        this.script.composeVariableReference(variableName, variableType));
    this.stack.declareIdentifier(variable);

    this.stack.push(this.script.composeIteratorExpression(variable.declarationExpression, path.asSequence()));
    if (ctx.fieldContext() != null) {
      final String contextFieldId = getFieldId(ctx.fieldContext());
      this.efxContext.declareContextVariable(variable,
          new FieldContext(contextFieldId, this.symbols.getAbsolutePathOfField(contextFieldId),
              this.symbols.getRelativePathOfField(contextFieldId, this.efxContext.symbol())));
    } else if (ctx.nodeContext() != null) {
      final String contextNodeId =
          getNodeId(ctx.nodeContext());
      this.efxContext.declareContextVariable(variable,
          new NodeContext(contextNodeId, this.symbols.getAbsolutePathOfNode(contextNodeId),
              this.symbols.getRelativePathOfNode(contextNodeId, this.efxContext.symbol())));
    }
  }

  @Override
  public void exitIteratorList(IteratorListContext ctx) {
    List<IteratorExpression> iterators = new ArrayList<>();
    for (int i = 0; i < ctx.iteratorExpression().size(); i++) {
      iterators.add(0, this.stack.pop(IteratorExpression.class));
    }
    this.stack.push(this.script.composeIteratorList(iterators));
  }

  @Override
  public void exitParenthesizedStringsFromIteration(ParenthesizedStringsFromIterationContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(StringSequenceExpression.class), StringSequenceExpression.class));
  }

  @Override
  public void exitParenthesizedNumbersFromIteration(ParenthesizedNumbersFromIterationContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(NumericSequenceExpression.class), NumericSequenceExpression.class));
  }

  @Override
  public void exitParenthesizedBooleansFromIteration(
      ParenthesizedBooleansFromIterationContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(BooleanSequenceExpression.class), BooleanSequenceExpression.class));
  }

  @Override
  public void exitParenthesizedDatesFromIteration(ParenthesizedDatesFromIterationContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(DateSequenceExpression.class), DateSequenceExpression.class));
  }

  @Override
  public void exitParenthesizedTimesFromIteration(ParenthesizedTimesFromIterationContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(TimeSequenceExpression.class), TimeSequenceExpression.class));
  }

  @Override
  public void exitParenthesizedDurationsFromITeration(
      ParenthesizedDurationsFromITerationContext ctx) {
    this.stack.push(this.script.composeParenthesizedExpression(
        this.stack.pop(DurationSequenceExpression.class), DurationSequenceExpression.class));
  }

  @Override
  public void enterStringSequenceFromIteration(StringSequenceFromIterationContext ctx) {
    this.stack.pushStackFrame();
  }

  @Override
  public void exitStringSequenceFromIteration(StringSequenceFromIterationContext ctx) {
    this.exitIterationExpression(StringExpression.class, StringSequenceExpression.class);
  }

  @Override
  public void enterNumericSequenceFromIteration(NumericSequenceFromIterationContext ctx) {
    this.stack.pushStackFrame();
  }

  @Override
  public void exitNumericSequenceFromIteration(NumericSequenceFromIterationContext ctx) {
    this.exitIterationExpression(NumericExpression.class, NumericSequenceExpression.class);
  }

  @Override
  public void enterBooleanSequenceFromIteration(BooleanSequenceFromIterationContext ctx) {
    this.stack.pushStackFrame();
  }

  @Override
  public void exitBooleanSequenceFromIteration(BooleanSequenceFromIterationContext ctx) {
    this.exitIterationExpression(BooleanExpression.class, BooleanSequenceExpression.class);
  }

  @Override
  public void enterDateSequenceFromIteration(DateSequenceFromIterationContext ctx) {
    this.stack.pushStackFrame();
  }

  @Override
  public void exitDateSequenceFromIteration(DateSequenceFromIterationContext ctx) {
    this.exitIterationExpression(DateExpression.class, DateSequenceExpression.class);
  }

  @Override
  public void enterTimeSequenceFromIteration(TimeSequenceFromIterationContext ctx) {
    this.stack.pushStackFrame();
  }

  @Override
  public void exitTimeSequenceFromIteration(TimeSequenceFromIterationContext ctx) {
    this.exitIterationExpression(TimeExpression.class, TimeSequenceExpression.class);
  }

  @Override
  public void enterDurationSequenceFromIteration(DurationSequenceFromIterationContext ctx) {
    this.stack.pushStackFrame();
  }

  @Override
  public void exitDurationSequenceFromIteration(DurationSequenceFromIterationContext ctx) {
    this.exitIterationExpression(DurationExpression.class, DurationSequenceExpression.class);
  }

  public <T1 extends ScalarExpression, T2 extends SequenceExpression> void exitIteratorExpression(String variableName,
      Class<T1> variableType, Class<T2> listType) {
    Expression declarationExpression = this.script.composeVariableDeclaration(variableName, variableType);
    SequenceExpression initialisationExpression = this.stack.pop(listType);
    ScalarExpression referenceExpression = this.script.composeVariableReference(variableName, variableType);
    Variable variable = new Variable(variableName, declarationExpression, initialisationExpression,
        referenceExpression);
    this.stack.declareIdentifier(variable);
    this.stack.push(this.script.composeIteratorExpression(variable.declarationExpression, initialisationExpression));
  }

  /**
   * Composes an iteration, and closes the scope of the variables of its iterators, which the
   * iteration opened when it was entered.
   */
  public <T extends ScalarExpression> void exitIterationExpression(
      Class<T> expressionType,
      Class<? extends SequenceExpression> targetListType) {
    T expression = this.stack.pop(expressionType);
    IteratorListExpression iterators = this.stack.pop(IteratorListExpression.class);
    this.stack
        .push(this.script.composeForExpression(iterators, expression, targetListType));
    this.stack.popStackFrame();
  }

  // #endregion Iterators -----------------------------------------------------

  // #region Literals ---------------------------------------------------------

  @Override
  public void exitNumericLiteral(NumericLiteralContext ctx) {
    this.stack.push(this.script.getNumericLiteralEquivalent(ctx.getText()));
  }

  @Override
  public void exitStringLiteral(StringLiteralContext ctx) {
    this.stack.push(this.script.getStringLiteralEquivalent(ctx.getText()));
  }

  @Override
  public void exitTrueBooleanLiteral(TrueBooleanLiteralContext ctx) {
    this.stack.push(this.script.getBooleanEquivalent(true));
  }

  @Override
  public void exitFalseBooleanLiteral(FalseBooleanLiteralContext ctx) {
    this.stack.push(this.script.getBooleanEquivalent(false));
  }

  @Override
  public void exitDateLiteral(DateLiteralContext ctx) {
    this.stack.push(this.script.getDateLiteralEquivalent(ctx.DATE().getText()));
  }

  @Override
  public void exitTimeLiteral(TimeLiteralContext ctx) {
    this.stack.push(this.script.getTimeLiteralEquivalent(ctx.TIME().getText()));
  }

  @Override
  public void exitDurationLiteral(DurationLiteralContext ctx) {
    this.stack.push(this.script.getDurationLiteralEquivalent(ctx.getText()));
  }

  // #endregion Literals ------------------------------------------------------

  // #region References -------------------------------------------------------

  @Override
  public void exitSimpleNodeReference(SimpleNodeReferenceContext ctx) {
    this.stack.push(
        this.symbols.getRelativePathOfNode(ctx.NodeId().getText(), this.efxContext.symbol()));
  }

  @Override
  public void exitSimpleFieldReference(SimpleFieldReferenceContext ctx) {
    this.stack.push(
        symbols.getRelativePathOfField(ctx.FieldId().getText(), this.efxContext.symbol()));
  }

  @Override
  public void enterAbsoluteFieldReference(AbsoluteFieldReferenceContext ctx) {
    if (ctx.Slash() != null) {
      this.efxContext.push(null);
    }
  }

  @Override
  public void exitAbsoluteFieldReference(AbsoluteFieldReferenceContext ctx) {
    if (ctx.Slash() != null) {
      this.efxContext.pop();
    }
  }

  @Override
  public void enterAbsoluteNodeReference(AbsoluteNodeReferenceContext ctx) {
    if (ctx.Slash() != null) {
      this.efxContext.push(null);
    }
  }

  @Override
  public void exitAbsoluteNodeReference(AbsoluteNodeReferenceContext ctx) {
    if (ctx.Slash() != null) {
      this.efxContext.pop();
    }
  }


  // #region References with Predicates ---------------------------------------

  @Override
  public void exitNodeReferenceWithPredicate(NodeReferenceWithPredicateContext ctx) {
    if (ctx.predicate() != null) {
      BooleanExpression predicate = this.stack.pop(BooleanExpression.class);
      PathExpression nodeReference = this.stack.pop(NodePath.class);
      this.stack.push(this.script.composeNodeReferenceWithPredicate(nodeReference, predicate));
    }
  }

  @Override
  public void exitFieldReferenceWithPredicate(FieldReferenceWithPredicateContext ctx) {
    if (ctx.predicate() != null) {
      BooleanExpression predicate = this.stack.pop(BooleanExpression.class);
      PathExpression fieldReference = this.stack.pop(PathExpression.class);
      this.stack.push(this.script.composeFieldReferenceWithPredicate(fieldReference, predicate));
    }
  }

  /**
   * Any field references in the predicate must be resolved relative to the node or field on which
   * the predicate is applied. Therefore we need to switch to that context while the predicate is
   * being parsed.
   * 
   * @param ctx The predicate context
   */
  @Override
  public void enterPredicate(PredicateContext ctx) {
    var parent = ctx.getParent();
    if (parent instanceof NodeReferenceWithPredicateContext) {
      final String nodeId = getNodeId((NodeReferenceWithPredicateContext) parent);
      this.efxContext.pushNodeContext(nodeId);
    } else if (parent instanceof FieldReferenceWithPredicateContext) {
      final String fieldId = getFieldId((FieldReferenceWithPredicateContext) parent);
      this.efxContext.pushFieldContext(fieldId);
    } else {
      throw TranslatorConfigurationException.unhandledPredicateContext(parent.getClass().getSimpleName());
    }
  }

  /**
   * After the predicate is parsed we need to switch back to the previous context.
   */
  @Override
  public void exitPredicate(PredicateContext ctx) {
    this.efxContext.pop();
  }

  @SuppressWarnings("removal")
  @Override
  public void exitFieldReferenceWithAxis(FieldReferenceWithAxisContext ctx) {
    if (ctx.axis() != null) {
      this.stack.push(this.script.composeFieldReferenceWithAxis(
          this.stack.pop(PathExpression.class), ctx.axis().Axis().getText()));
    }
  }

  // #endregion References with Predicates ------------------------------------

  // #region External References ----------------------------------------------

  @SuppressWarnings("removal")
  @Override
  public void exitNoticeReference(NoticeReferenceContext ctx) {
    this.stack.push(this.script.composeExternalReference(this.stack.pop(StringExpression.class)));
  }

  @Override
  public void enterFieldReferenceInOtherNotice(FieldReferenceInOtherNoticeContext ctx) {
    if (ctx.noticeReference() != null) {
      // We push a null context as we switch to an external notice and we need XPaths to be absolute
      this.efxContext.push(null);
    }
  }

  @SuppressWarnings("removal")
  @Override
  public void exitFieldReferenceInOtherNotice(FieldReferenceInOtherNoticeContext ctx) {
    if (ctx.noticeReference() != null) {
      PathExpression field = this.stack.pop(PathExpression.class);
      PathExpression notice = this.stack.pop(PathExpression.class);
      this.stack.push(this.script.composeFieldInExternalReference(notice, field));

      // Finally, pop the null context we pushed during enterFieldReferenceInOtherNotice
      this.efxContext.pop();
    }
  }

  // #endregion External References -------------------------------------------

  // #region Value References -------------------------------------------------

  @Override
  public void exitScalarFromFieldReference(ScalarFromFieldReferenceContext ctx) {

    PathExpression path = this.stack.pop(PathExpression.class);
    String fieldId = getFieldId(ctx.fieldReference());
    if (this.symbols.isAttributeField(fieldId)) {
      this.stack.push(this.script.composeFieldAttributeReference(
          this.script.contextualizePath(
              this.symbols.getAbsolutePathOfFieldWithoutTheAttribute(fieldId), this.efxContext.peek().absolutePath()),
          this.symbols.getAttributeNameFromAttributeField(fieldId),
          ScalarPath.fromFieldType.get(FieldTypes.fromString(this.symbols.getTypeOfField(fieldId)))));
    } else {
      this.stack.push(this.script.composeFieldValueReference(path));
    }
  }

  @Override
  public void exitSequenceFromFieldReference(SequenceFromFieldReferenceContext ctx) {
    PathExpression path = this.stack.pop(PathExpression.class);
    String fieldId = getFieldId(ctx.fieldReference());
    if (this.symbols.isAttributeField(fieldId)) {
      this.stack.push(this.script.composeFieldAttributeReference(
          this.script.contextualizePath(
              this.symbols.getAbsolutePathOfFieldWithoutTheAttribute(fieldId), this.efxContext.peek().absolutePath()),
          this.symbols.getAttributeNameFromAttributeField(fieldId),
          ScalarPath.fromFieldType.get(FieldTypes.fromString(this.symbols.getTypeOfField(fieldId)))));
    } else {
      this.stack.push(this.script.composeFieldValueReference(path));
    }
  }

  /**
   * A selector-block yields the reference itself rather than its value: the value step that every
   * other reference position applies is deliberately not composed here. The path is otherwise
   * resolved exactly as it would be in an expression-block, relative to the declared context
   * unless the author wrote it as an absolute reference.
   */
  @Override
  public void exitSelection(final SelectionContext ctx) {
    if (ctx.attributeReference() != null) {
      // attributeReference has no exit handler of its own, so the attribute step is composed here
      // rather than globally, which would double-compose it for the scalar and sequence positions.
      this.stack.push(this.script.composeFieldAttributeReference(
          this.stack.pop(PathExpression.class),
          ctx.attributeReference().Identifier().getText(), StringPath.class));
    }
  }

  @Override
  public void exitScalarFromAttributeReference(ScalarFromAttributeReferenceContext ctx) {
    this.stack.push(this.script.composeFieldAttributeReference(this.stack.pop(PathExpression.class),
        ctx.attributeReference().Identifier().getText(), StringPath.class));
  }

  @Override
  public void exitSequenceFromAttributeReference(SequenceFromAttributeReferenceContext ctx) {
    this.stack.push(this.script.composeFieldAttributeReference(this.stack.pop(PathExpression.class),
        ctx.attributeReference().Identifier().getText(), StringPath.class));
  }

  // #endregion Value References ----------------------------------------------

  // #region References with context override ---------------------------------

  /**
   * Handles expressions of the form ContextField::ReferencedField. Changes the context before the
   * reference is resolved.
   */
  @Override
  public void exitContextFieldSpecifier(ContextFieldSpecifierContext ctx) {
    final PathExpression contextFieldPath = this.stack.pop(PathExpression.class);
    final String contextFieldId = getFieldId(ctx.fieldContext());
    this.efxContext
        .push(new FieldContext(contextFieldId, this.symbols.getAbsolutePathOfField(contextFieldId),
            contextFieldPath));
  }


  /**
   * Handles expressions of the form ContextField::ReferencedField. Changes the context before the
   * reference is resolved.
   */
  @Override
  public void exitFieldReferenceWithFieldContextOverride(
      FieldReferenceWithFieldContextOverrideContext ctx) {
    if (ctx.contextFieldSpecifier() != null) {
      final PathExpression field = this.stack.pop(PathExpression.class);
      this.stack.push(this.script.joinPaths(this.efxContext.relativePath(), field));
      this.efxContext.pop(); // Restores the previous context
    }
  }

  /**
   * Handles expressions of the form ContextNode::ReferencedField. Changes the context before the
   * reference is resolved.
   */
  @Override
  public void exitContextNodeSpecifier(ContextNodeSpecifierContext ctx) {
    final PathExpression contextNodePath = this.stack.pop(PathExpression.class);
    final String contextNodeId = getNodeId(ctx.node);
    this.efxContext
        .push(new NodeContext(contextNodeId, this.symbols.getAbsolutePathOfNode(contextNodeId),
            contextNodePath));
  }

  /**
   * Handles expressions of the form ContextNode::ReferencedField. Restores the context after the
   * reference is resolved.
   */
  @Override
  public void exitFieldReferenceWithNodeContextOverride(
      FieldReferenceWithNodeContextOverrideContext ctx) {
    if (ctx.contextNodeSpecifier() != null) {
      final PathExpression field = this.stack.pop(PathExpression.class);
      this.stack.push(this.script.joinPaths(this.efxContext.relativePath(), field));
      this.efxContext.pop(); // Restores the previous context
    }
  }

  /**
   * Takes the context that a context variable holds. A parameter or a variable that holds a value
   * names no context.
   */
  @Override
  public void exitContextVariableSpecifier(ContextVariableSpecifierContext ctx) {
    final String name = getVariableName(ctx.variableReference());
    final Context variableContext =
        this.stack.getVariable(name).map(this.efxContext::getContextFromVariable).orElse(null);
    if (variableContext == null) {
      throw InvalidIdentifierException.notAContextVariable(ctx.variableReference(),
          this.stack.getParameter(name).isPresent() ? ParsedParameter.describe(name)
              : Variable.describe(name));
    }
    if (variableContext.isFieldContext()) {
      this.efxContext.push(new FieldContext(variableContext.symbol(),
          this.symbols.getAbsolutePathOfField(variableContext.symbol()), this.symbols
              .getRelativePathOfField(variableContext.symbol(), this.efxContext.symbol())));
    } else if (variableContext.isNodeContext()) {
      this.efxContext.push(new NodeContext(variableContext.symbol(),
          this.symbols.getAbsolutePathOfNode(variableContext.symbol()), this.symbols
              .getRelativePathOfNode(variableContext.symbol(), this.efxContext.symbol())));
    } else {
      throw TranslatorConfigurationException.unhandledVariableContext(variableContext.getClass().getSimpleName());
    }
  }

  @Override
  public void exitFieldReferenceWithVariableContextOverride(
      FieldReferenceWithVariableContextOverrideContext ctx) {
    if (ctx.contextVariableSpecifier() != null) {
      final PathExpression field = this.stack.pop(PathExpression.class);
      final PathExpression contextVariable = this.stack.pop(PathExpression.class);
      this.stack.push(this.script.joinPaths(contextVariable, field));
      this.efxContext.pop(); // Restores the previous context
    }
  }

  // #endregion References with context override ------------------------------

  // #region Other References -------------------------------------------------

  @Override
  public void exitCodelistReference(CodelistReferenceContext ctx) {
    this.stack.push(this.script.composeList(this.symbols.expandCodelist(ctx.codeListId.getText())
        .stream().map(s -> this.script.getStringLiteralFromUnquotedString(s))
        .collect(Collectors.toList()), StringSequenceExpression.class));
  }

  @Override
  public void exitVariableReference(VariableReferenceContext ctx) {
    String variableName = getVariableName(ctx);
    this.stack.pushIdentifierReference(variableName);
  }
  
  // #endregion Other References ----------------------------------------------

  // #endregion References ----------------------------------------------------

  // #region Parameter Declarations -------------------------------------------


  @Override
  public void exitStringParameterDeclaration(StringParameterDeclarationContext ctx) {
    this.exitParameterDeclaration(ctx, getVariableName(ctx), StringExpression.class);
  }

  @Override
  public void exitNumericParameterDeclaration(NumericParameterDeclarationContext ctx) {
    this.exitParameterDeclaration(ctx, getVariableName(ctx), NumericExpression.class);
  }

  @Override
  public void exitBooleanParameterDeclaration(BooleanParameterDeclarationContext ctx) {
    this.exitParameterDeclaration(ctx, getVariableName(ctx), BooleanExpression.class);
  }

  @Override
  public void exitDateParameterDeclaration(DateParameterDeclarationContext ctx) {
    this.exitParameterDeclaration(ctx, getVariableName(ctx), DateExpression.class);
  }

  @Override
  public void exitTimeParameterDeclaration(TimeParameterDeclarationContext ctx) {
    this.exitParameterDeclaration(ctx, getVariableName(ctx), TimeExpression.class);
  }

  @Override
  public void exitDurationParameterDeclaration(DurationParameterDeclarationContext ctx) {
    this.exitParameterDeclaration(ctx, getVariableName(ctx), DurationExpression.class);
  }

  private void exitParameterDeclaration(ParserRuleContext ctx, String parameterName, Class<? extends TypedExpression> parameterType) {
    if (this.expressionParameters.isEmpty()) {
      throw InvalidArgumentException.missingArgument(ctx, ParsedParameter.describe(parameterName));
    }

    ParsedParameter parameter = new ParsedParameter(parameterName,
        this.translateParameter(this.expressionParameters.pop(), parameterType));
    this.stack.declareIdentifier(parameter);
  }

  // #endregion Parameter Declarations ----------------------------------------

  // #region Boolean functions ------------------------------------------------

  @Override
  public void exitNotFunction(NotFunctionContext ctx) {
    this.stack.push(this.script.composeLogicalNot(this.stack.pop(BooleanExpression.class)));
  }

  @Override
  public void exitContainsFunction(ContainsFunctionContext ctx) {
    final StringExpression needle = this.stack.pop(StringExpression.class);
    final StringExpression haystack = this.stack.pop(StringExpression.class);
    this.stack.push(this.script.composeContainsCondition(haystack, needle));
  }

  @Override
  public void exitStartsWithFunction(StartsWithFunctionContext ctx) {
    final StringExpression startsWith = this.stack.pop(StringExpression.class);
    final StringExpression text = this.stack.pop(StringExpression.class);
    this.stack.push(this.script.composeStartsWithCondition(text, startsWith));
  }

  @Override
  public void exitEndsWithFunction(EndsWithFunctionContext ctx) {
    final StringExpression endsWith = this.stack.pop(StringExpression.class);
    final StringExpression text = this.stack.pop(StringExpression.class);
    this.stack.push(this.script.composeEndsWithCondition(text, endsWith));
  }

  @Override
  public void exitSequenceEqualFunction(SequenceEqualFunctionContext ctx) {
    final SequenceExpression two = this.stack.pop(SequenceExpression.class);
    final SequenceExpression one = this.stack.pop(SequenceExpression.class);
    this.stack.push(this.script.composeSequenceEqualFunction(one, two));
  }

  // #endregion Boolean functions ---------------------------------------------

  // #region Numeric functions ------------------------------------------------

  @Override
  public void exitCountFunction(CountFunctionContext ctx) {
    final SequenceExpression expression = this.stack.pop(SequenceExpression.class);
    this.stack.push(this.script.composeCountOperation(expression));
  }

  @Override
  public void exitNumberFunction(NumberFunctionContext ctx) {
    this.stack.push(this.script.composeToNumberConversion(this.stack.pop(StringExpression.class)));
  }

  @Override
  public void exitSumFunction(SumFunctionContext ctx) {
    this.stack.push(this.script.composeSumOperation(this.stack.pop(NumericSequenceExpression.class)));
  }

  @Override
  public void exitStringLengthFunction(StringLengthFunctionContext ctx) {
    this.stack
        .push(this.script.composeStringLengthCalculation(this.stack.pop(StringExpression.class)));
  }

  // #endregion Numeric functions ---------------------------------------------

  // #region String functions -------------------------------------------------

  @Override
  public void exitSubstringFunction(SubstringFunctionContext ctx) {
    final NumericExpression length =
        ctx.length != null ? this.stack.pop(NumericExpression.class) : null;
    final NumericExpression start = this.stack.pop(NumericExpression.class);
    final StringExpression text = this.stack.pop(StringExpression.class);
    if (length != null) {
      this.stack.push(this.script.composeSubstringExtraction(text, start, length));
    } else {
      this.stack.push(this.script.composeSubstringExtraction(text, start));
    }
  }

  @Override
  public void exitToStringFunction(ToStringFunctionContext ctx) {
    this.stack.push(this.script.composeToStringConversion(this.stack.pop(NumericExpression.class)));
  }

  @Override
  public void exitConcatFunction(ConcatFunctionContext ctx) {
    if (this.stack.empty() || ctx.stringExpression().size() == 0) {
      this.stack.push(this.script.composeStringConcatenation(Collections.emptyList()));
      return;
    }

    List<StringExpression> list = new ArrayList<>();
    for (int i = 0; i < ctx.stringExpression().size(); i++) {
      list.add(0, this.stack.pop(StringExpression.class));
    }
    this.stack.push(this.script.composeStringConcatenation(list));
  }

  @Override
  public void exitFormatNumberFunction(FormatNumberFunctionContext ctx) {
    final StringExpression format = this.stack.pop(StringExpression.class);
    final NumericExpression number = this.stack.pop(NumericExpression.class);
    this.stack.push(this.script.composeNumberFormatting(number, format));
  }

  // #endregion String functions ----------------------------------------------

  // #region Date functions ---------------------------------------------------

  @Override
  public void exitDateFromStringFunction(DateFromStringFunctionContext ctx) {
    this.stack.push(this.script.composeToDateConversion(this.stack.pop(StringExpression.class)));
  }

  @Override
  public void exitDatePlusMeasureFunction(DatePlusMeasureFunctionContext ctx) {
    DurationExpression right = this.stack.pop(DurationExpression.class);
    DateExpression left = this.stack.pop(DateExpression.class);
    this.stack.push(this.script.composeAddition(left, right));
  }

  @Override
  public void exitDateMinusMeasureFunction(DateMinusMeasureFunctionContext ctx) {
    DurationExpression right = this.stack.pop(DurationExpression.class);
    DateExpression left = this.stack.pop(DateExpression.class);
    this.stack.push(this.script.composeSubtraction(left, right));
  }

  // #endregion Date functions ------------------------------------------------

  // #region Time functions ---------------------------------------------------

  @Override
  public void exitTimeFromStringFunction(TimeFromStringFunctionContext ctx) {
    this.stack.push(this.script.composeToTimeConversion(this.stack.pop(StringExpression.class)));
  }

  // #endregion Time functions ----------------------------------------------

  // #region Duration Functions -----------------------------------------------

  @Override
  public void exitDayTimeDurationFromStringFunction(DayTimeDurationFromStringFunctionContext ctx) {
    this.stack.push(
        this.script.composeToDayTimeDurationConversion(this.stack.pop(StringExpression.class)));
  }

  @Override
  public void exitYearMonthDurationFromStringFunction(
      YearMonthDurationFromStringFunctionContext ctx) {
    this.stack.push(
        this.script.composeToYearMonthDurationConversion(this.stack.pop(StringExpression.class)));
  }

  // #endregion Duration Functions -------------------------------------------- 

  // #region Sequence Functions -----------------------------------------------

  @Override
  public void exitDistinctValuesFunction(DistinctValuesFunctionContext ctx) {
    var sequence = this.stack.peek();
    assert sequence instanceof TypedExpression : "Expected a TypedExpression at the top of the stack.";
    final Class<?> sequenceType = ((TypedExpression) sequence).getDataType();
    if (EfxDataType.String.class.isAssignableFrom(sequenceType)) {
      this.exitDistinctValuesFunction(StringSequenceExpression.class);
    } else if (EfxDataType.Number.class.isAssignableFrom(sequenceType)) {
      this.exitDistinctValuesFunction(NumericSequenceExpression.class);
    } else if (EfxDataType.Boolean.class.isAssignableFrom(sequenceType)) {
      this.exitDistinctValuesFunction(BooleanSequenceExpression.class);
    } else if (EfxDataType.Date.class.isAssignableFrom(sequenceType)) {
      this.exitDistinctValuesFunction(DateSequenceExpression.class);
    } else if (EfxDataType.Time.class.isAssignableFrom(sequenceType)) {
      this.exitDistinctValuesFunction(TimeSequenceExpression.class);
    } else if (EfxDataType.Duration.class.isAssignableFrom(sequenceType)) {
      this.exitDistinctValuesFunction(DurationSequenceExpression.class);
    } else {
      throw InvalidArgumentException.unsupportedSequenceType(ctx, sequenceType.getSimpleName(),
          EfxLexer.VOCABULARY.getLiteralName(EfxLexer.DistinctValuesFunction));
    }
  }

  private <T extends SequenceExpression> void exitDistinctValuesFunction(
      Class<T> listType) {
    final T list = this.stack.pop(listType);
    this.stack.push(this.script.composeDistinctValuesFunction(list, listType));
  }

  @Override
  public void exitUnionFunction(UnionFunctionContext ctx) {
    var sequence = this.stack.peek();
    assert sequence instanceof TypedExpression : "Expected a TypedExpression at the top of the stack.";
    final Class<?> sequenceType = ((TypedExpression)sequence).getDataType();
    if (EfxDataType.String.class.isAssignableFrom(sequenceType)) {
      this.exitUnionFunction(StringSequenceExpression.class);
    } else if (EfxDataType.Number.class.isAssignableFrom(sequenceType)) {
      this.exitUnionFunction(NumericSequenceExpression.class);
    } else if (EfxDataType.Boolean.class.isAssignableFrom(sequenceType)) {
      this.exitUnionFunction(BooleanSequenceExpression.class);
    } else if (EfxDataType.Date.class.isAssignableFrom(sequenceType)) {
      this.exitUnionFunction(DateSequenceExpression.class);
    } else if (EfxDataType.Time.class.isAssignableFrom(sequenceType)) {
      this.exitUnionFunction(TimeSequenceExpression.class);
    } else if (EfxDataType.Duration.class.isAssignableFrom(sequenceType)) {
      this.exitUnionFunction(DurationSequenceExpression.class);
    } else {
      throw InvalidArgumentException.unsupportedSequenceType(ctx, sequenceType.getSimpleName(),
          EfxLexer.VOCABULARY.getLiteralName(EfxLexer.UnionFunction));
    }
  }

  private <T extends SequenceExpression> void exitUnionFunction(
      Class<T> listType) {
    final T two = this.stack.pop(listType);
    final T one = this.stack.pop(listType);
    this.stack.push(this.script.composeUnionFunction(one, two, listType));
  }

  @Override
  public void exitIntersectFunction(IntersectFunctionContext ctx) {
    var sequence = this.stack.peek();
    assert sequence instanceof TypedExpression : "Expected a TypedExpression at the top of the stack.";
    final Class<?> sequenceType = ((TypedExpression)sequence).getDataType();
    if (EfxDataType.String.class.isAssignableFrom(sequenceType)) {
      this.exitIntersectFunction(StringSequenceExpression.class);
    } else if (EfxDataType.Number.class.isAssignableFrom(sequenceType)) {
      this.exitIntersectFunction(NumericSequenceExpression.class);
    } else if (EfxDataType.Boolean.class.isAssignableFrom(sequenceType)) {
      this.exitIntersectFunction(BooleanSequenceExpression.class);
    } else if (EfxDataType.Date.class.isAssignableFrom(sequenceType)) {
      this.exitIntersectFunction(DateSequenceExpression.class);
    } else if (EfxDataType.Time.class.isAssignableFrom(sequenceType)) {
      this.exitIntersectFunction(TimeSequenceExpression.class);
    } else if (EfxDataType.Duration.class.isAssignableFrom(sequenceType)) {
      this.exitIntersectFunction(DurationSequenceExpression.class);
    } else {
      throw InvalidArgumentException.unsupportedSequenceType(ctx, sequenceType.getSimpleName(),
          EfxLexer.VOCABULARY.getLiteralName(EfxLexer.IntersectFunction));
    }
  }

  private <T extends SequenceExpression> void exitIntersectFunction(
      Class<T> listType) {
    final T two = this.stack.pop(listType);
    final T one = this.stack.pop(listType);
    this.stack.push(this.script.composeIntersectFunction(one, two, listType));
  }

  @Override
  public void exitExceptFunction(ExceptFunctionContext ctx) {
    var sequence = this.stack.peek();
    assert sequence instanceof TypedExpression : "Expected a TypedExpression at the top of the stack.";
    final Class<?> sequenceType = ((TypedExpression)sequence).getDataType();
    if (EfxDataType.String.class.isAssignableFrom(sequenceType)) {
      this.exitExceptFunction(StringSequenceExpression.class);
    } else if (EfxDataType.Number.class.isAssignableFrom(sequenceType)) {
      this.exitExceptFunction(NumericSequenceExpression.class);
    } else if (EfxDataType.Boolean.class.isAssignableFrom(sequenceType)) {
      this.exitExceptFunction(BooleanSequenceExpression.class);
    } else if (EfxDataType.Date.class.isAssignableFrom(sequenceType)) {
      this.exitExceptFunction(DateSequenceExpression.class);
    } else if (EfxDataType.Time.class.isAssignableFrom(sequenceType)) {
      this.exitExceptFunction(TimeSequenceExpression.class);
    } else if (EfxDataType.Duration.class.isAssignableFrom(sequenceType)) {
      this.exitExceptFunction(DurationSequenceExpression.class);
    } else {
      throw InvalidArgumentException.unsupportedSequenceType(ctx, sequenceType.getSimpleName(),
          EfxLexer.VOCABULARY.getLiteralName(EfxLexer.ExceptFunction));
    }
  }

  private <T extends SequenceExpression> void exitExceptFunction(
      Class<T> listType) {
    final T two = this.stack.pop(listType);
    final T one = this.stack.pop(listType);
    this.stack.push(this.script.composeExceptFunction(one, two, listType));
  }
  
  // #endregion Sequence Functions --------------------------------------------

  // #region Helpers ----------------------------------------------------------

  protected static String getLexerSymbol(int tokenType) {
    return EfxLexer.VOCABULARY.getLiteralName(tokenType).replaceAll("^'|'$", "");
  }
  // #region Variable Names ---------------------------------------------------

  private static String getVariableName(String efxVariableIdentifier) {
    return StringUtils.stripStart(efxVariableIdentifier, "$");
  }

  private static String getVariableName(VariableReferenceContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  protected static String getVariableName(ContextVariableDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(StringVariableDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(NumericVariableDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(BooleanVariableDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(DateVariableDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(TimeVariableDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(DurationVariableDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(StringParameterDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(NumericParameterDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(BooleanParameterDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(DateParameterDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(TimeParameterDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  private static String getVariableName(DurationParameterDeclarationContext ctx) {
    return getVariableName(ctx.Variable().getText());
  }

  // #endregion Variable Names ---------------------------------------------------

  // #endregion Helpers -------------------------------------------------------
}
