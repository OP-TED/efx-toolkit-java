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
package eu.europa.ted.efx.xpath;

import static java.util.Map.entry;

import java.lang.reflect.Constructor;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.antlr.v4.runtime.misc.ParseCancellationException;

import eu.europa.ted.eforms.sdk.component.SdkComponent;
import eu.europa.ted.eforms.sdk.component.SdkComponentType;
import eu.europa.ted.eforms.xpath.XPathProcessor.Simplification;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.Precedence;
import eu.europa.ted.efx.model.expressions.TypedExpression;
import eu.europa.ted.efx.model.expressions.iteration.IteratorExpression;
import eu.europa.ted.efx.model.expressions.iteration.IteratorListExpression;
import eu.europa.ted.efx.model.expressions.LiteralExpression;
import eu.europa.ted.efx.model.expressions.scalar.BooleanExpression;
import eu.europa.ted.efx.model.expressions.scalar.BooleanLiteral;
import eu.europa.ted.efx.model.expressions.scalar.DateExpression;
import eu.europa.ted.efx.model.expressions.scalar.DateLiteral;
import eu.europa.ted.efx.model.expressions.scalar.DateTimeExpression;
import eu.europa.ted.efx.model.expressions.scalar.DateTimeLiteral;
import eu.europa.ted.efx.model.expressions.scalar.DurationExpression;
import eu.europa.ted.efx.model.expressions.scalar.DurationLiteral;
import eu.europa.ted.efx.model.expressions.scalar.NumericExpression;
import eu.europa.ted.efx.model.expressions.scalar.NumericLiteral;
import eu.europa.ted.efx.model.expressions.scalar.ScalarExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringExpression;
import eu.europa.ted.efx.model.expressions.scalar.StringLiteral;
import eu.europa.ted.efx.model.expressions.scalar.StringPath;
import eu.europa.ted.efx.model.expressions.scalar.TimeExpression;
import eu.europa.ted.efx.model.expressions.scalar.TimeLiteral;
import eu.europa.ted.efx.model.expressions.sequence.BooleanSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DateSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DateTimeSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.DurationSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.NodeSequencePath;
import eu.europa.ted.efx.model.expressions.sequence.NumericSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.SequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.StringSequenceExpression;
import eu.europa.ted.efx.model.expressions.sequence.StringSequencePath;
import eu.europa.ted.efx.model.expressions.sequence.TimeSequenceExpression;
import eu.europa.ted.efx.model.types.EfxDataType;

@SdkComponent(versions = {"2"},
    componentType = SdkComponentType.SCRIPT_GENERATOR)
public class XPathScriptGenerator implements ScriptGenerator {

  private static final BigInteger DAYS_IN_A_WEEK = BigInteger.valueOf(7);

  /**
   * Maps efx operators to xPath operators.
   */
  private static final Map<String, String> operators = Map.ofEntries(entry("+", "+"), //
      entry("-", "-"), //
      entry("*", "*"), //
      entry("/", "div"), //
      entry("%", "mod"), //
      entry("==", "="), //
      entry("!=", "!="), //
      entry("<", "<"), //
      entry("<=", "<="), //
      entry(">", ">"), //
      entry(">=", ">="));

  protected TranslatorOptions translatorOptions;

  public XPathScriptGenerator(TranslatorOptions translatorOptions) {
    this.translatorOptions = translatorOptions;
  }

  @Override
  public String composeComputation(PathExpression context, TypedExpression body) {
    // The simple map operator keeps the focus and the results of each occurrence, including duplicates.
    return "(" + context.getScript() + ") ! (" + body.getScript() + ")";
  }

  @Override
  public String composeSelection(PathExpression context, PathExpression path) {
    // A path combines nodes by identity in document order, even when several contexts reach the same node.
    return "(" + context.getScript() + ")/(" + path.getScript() + ")";
  }

  @Override
  public PathExpression composeNodeReferenceWithPredicate(PathExpression nodeReference,
      BooleanExpression predicate) {
    return Expression.instantiate(operandScript(nodeReference, Precedence.PRIMARY) + '[' + predicate.getScript() + ']', nodeReference.getClass());
  }

  @Override
  public PathExpression composeFieldReferenceWithPredicate(PathExpression fieldReference,
      BooleanExpression predicate) {
    return Expression.instantiate(operandScript(fieldReference, Precedence.PRIMARY) + '[' + predicate.getScript() + ']', fieldReference.getClass());
  }

  @Override
  public PathExpression composeFieldValueReference(PathExpression fieldReference) {
    if (fieldReference.is(EfxDataType.String.class)) {
      return Expression.instantiate(operandScript(fieldReference, Precedence.PRIMARY) + "/normalize-space(text())", fieldReference.getClass());
    }
    if (fieldReference.is(EfxDataType.Number.class)) {
      return Expression.instantiate(operandScript(fieldReference, Precedence.PRIMARY) + "/number()", fieldReference.getClass());
    }
    if (fieldReference.is(EfxDataType.Boolean.class)) {
      // The value of an indicator field is its text read as a boolean ('true' and '1' are the
      // true values of xs:boolean). The element alone would only tell whether the field is
      // present: a field holding false would count as true. One value per element, so that
      // count() still counts the fields.
      return Expression.instantiate(operandScript(fieldReference, Precedence.PRIMARY)
          + "/(normalize-space(text()) = ('true', '1'))", fieldReference.getClass());
    }
    if (fieldReference.is(EfxDataType.Date.class)) {
      return Expression.instantiate(operandScript(fieldReference, Precedence.PRIMARY) + "/xs:date(text())", fieldReference.getClass());
    }
    if (fieldReference.is(EfxDataType.Time.class)) {
      return Expression.instantiate(operandScript(fieldReference, Precedence.PRIMARY) + "/xs:time(text())", fieldReference.getClass());
    }
    if (fieldReference.is(EfxDataType.Duration.class)) {
      final String f = this.ownVariable("F");
      return Expression.instantiate("(for " + f + " in " + fieldReference.getScript() + //
          " return (if (" + f + "/@unitCode='WEEK')" + //
          " then xs:dayTimeDuration(concat('P', " + f + "/number() * 7, 'D'))" + //
          " else if (" + f + "/@unitCode='DAY')" + //
          " then xs:dayTimeDuration(concat('P', " + f + "/number(), 'D'))" + //
          " else if (" + f + "/@unitCode='YEAR')" + //
          " then xs:yearMonthDuration(concat('P', " + f + "/number(), 'Y'))" + //
          " else if (" + f + "/@unitCode='MONTH')" + //
          " then xs:yearMonthDuration(concat('P', " + f + "/number(), 'M'))" + //
          // " else if (" + fieldReference.script + ")" + //
          // " then fn:error('Invalid @unitCode')" + //
          " else ()))", fieldReference.getClass());
    }

    return Expression.from(fieldReference, fieldReference.getClass());
  }

  @Override
  public PathExpression composeFieldRawValueReference(PathExpression fieldReference) {
    String script = operandScript(fieldReference, Precedence.PRIMARY) + "/text()";
    if (fieldReference instanceof SequenceExpression) {
      return new StringSequencePath(script);
    }
    return new StringPath(script);
  }

  @Override
  public <T extends PathExpression> T composeFieldAttributeReference(PathExpression fieldReference,
      String attribute, Class<T> type) {
    return Expression.instantiate(
        operandScript(fieldReference, Precedence.PRIMARY) + (fieldReference.getScript().isEmpty() ? "" : "/") + "@" + attribute,
        type);
  }

  @Override
  public <T extends TypedExpression> T composeVariableReference(String variableName, Class<T> type) {
    return Expression.instantiate("$" + variableName, type);
  }

  @Override
  public <T extends TypedExpression> T composeParameterReference(String parameterName, Class<T> type) {
    return Expression.instantiate("$" + parameterName, type);
  }

  @Override
  public <T extends TypedExpression> T composeVariableDeclaration(String variableName, Class<T> type) {
    return Expression.instantiate("$" + variableName, type);
  }

  @Override
  public <T extends TypedExpression> T composeParameterDeclaration(String parameterName,
      Class<T> type) {
    return Expression.empty(type);
  }

  @Override
  public <T extends TypedExpression> T composeDictionaryLookup(String dictionaryName, StringExpression keyExpression,
      Class<T> type) {
        return Expression.instantiate(
            String.format("key(%s, %s)", quoted(dictionaryName), keyExpression.getScript()), type);
  }

  @Override
  public <T extends SequenceExpression> T composeList(List<? extends ScalarExpression> list,
      Class<T> type) {
    if (list == null || list.isEmpty()) {
      return Expression.instantiate("()", type);
    }

    final StringJoiner joiner = new StringJoiner(",", "(", ")");
    for (final ScalarExpression item : list) {
      joiner.add(item.getScript());
    }
    return Expression.instantiate(joiner.toString(), type);
  }

  @Override
  public NumericLiteral getNumericLiteralEquivalent(String literal) {
    return Expression.instantiate(literal,
        literal.startsWith("-") ? Precedence.UNARY : Precedence.PRIMARY, NumericLiteral.class);
  }

  @Override
  public StringLiteral getStringLiteralEquivalent(String literal) {
    return new StringLiteral(efxToXPathLiteral(literal));
  }

  @Override
  public BooleanLiteral getBooleanEquivalent(boolean value) {
    return new BooleanLiteral(value ? "true()" : "false()");
  }

  @Override
  public DateLiteral getDateLiteralEquivalent(String literal) {
    return new DateLiteral("xs:date(" + quoted(literal) + ")");
  }

  @Override
  public TimeLiteral getTimeLiteralEquivalent(String literal) {
    return new TimeLiteral("xs:time(" + quoted(literal) + ")");
  }

  @Override
  public DateTimeLiteral getDateTimeLiteralEquivalent(String literal) {
    return new DateTimeLiteral("xs:dateTime(" + quoted(literal) + ")");
  }

  @Override
  public DurationLiteral getDurationLiteralEquivalent(final String literal) {
    if (literal.contains("M") || literal.contains("Y")) {
      return new DurationLiteral("xs:yearMonthDuration(" + quoted(literal) + ")");
    }
    if (literal.contains("W")) {
      return new DurationLiteral(
          "xs:dayTimeDuration(" + quoted(this.daysOfWeeksLiteral(literal)) + ")");
    }
    return new DurationLiteral("xs:dayTimeDuration(" + quoted(literal) + ")");
  }

  @Override
  public BooleanExpression composeContainsCondition(
      ScalarExpression needle, SequenceExpression haystack) {
    return Expression.instantiate(operandScript(needle, Precedence.ADDITIVE) + " = "
        + operandScript(haystack, Precedence.ADDITIVE), Precedence.COMPARISON, BooleanExpression.class);
  }

  @Override
  public BooleanExpression composePatternMatchCondition(StringExpression expression,
      String pattern) {
    return new BooleanExpression(
        String.format("fn:matches(normalize-space(%s), %s)", expression.getScript(),
            efxToXPathLiteral(pattern)));
  }

  @Override
  public BooleanExpression composeAllSatisfy(
      IteratorListExpression iterators, BooleanExpression booleanExpression) {
    return Expression.instantiate(
        "every " + iterators.getScript() + " satisfies " + booleanExpression.getScript(),
        Precedence.PREFIX, BooleanExpression.class);
  }

  @Override
  public BooleanExpression composeAnySatisfies(
      IteratorListExpression iterators, BooleanExpression booleanExpression) {
    return Expression.instantiate(
        "some " + iterators.getScript() + " satisfies " + booleanExpression.getScript(),
        Precedence.PREFIX, BooleanExpression.class);
  }

  @Override
  public <T extends TypedExpression> T composeConditionalExpression(BooleanExpression condition,
      T whenTrue, T whenFalse, Class<T> type) {
    return Expression.instantiate(
        "(if (" + condition.getScript() + ") then " + whenTrue.getScript() + " else " + whenFalse.getScript() + ")",
        type);
  }

  @Override
  public <T extends SequenceExpression> T composeForExpression(
      IteratorListExpression iterators, ScalarExpression expression, Class<T> targetListType) {
    return Expression.instantiate("for " + iterators.getScript() + " return " + expression.getScript(),
        Precedence.PREFIX, targetListType);
  }

  @Override
  public <T extends SequenceExpression> T composeForExpression(
      IteratorListExpression iterators, SequenceExpression expression, Class<T> targetListType) {
    return Expression.instantiate("for " + iterators.getScript() + " return " + expression.getScript(),
        Precedence.PREFIX, targetListType);
  }

  @Override
  public IteratorExpression composeIteratorExpression(Expression variableDeclarationExpression, SequenceExpression sourceList) {
    return new IteratorExpression(variableDeclarationExpression.getScript() + " in " + sourceList.getScript());
  }

  @Override
  public IteratorListExpression composeIteratorList(List<IteratorExpression> iterators) {
    return new IteratorListExpression(
        iterators.stream().map(i -> i.getScript()).collect(Collectors.joining(", ", "", "")));
  }

  @Override
  public <T extends Expression> T composeParenthesizedExpression(T expression, Class<T> type) {
    try {
      Constructor<T> ctor = type.getConstructor(String.class);
      return ctor.newInstance("(" + expression.getScript() + ")");
    } catch (Exception e) {
      throw new ParseCancellationException(e);
    }
  }


  @Override
  public PathExpression joinPaths(final PathExpression first, final PathExpression second) {
    // Every step of both paths is kept. A context override means the value of the field by a path
    // that starts at the context, so where the context is not present in the notice there is no
    // starting point and nothing is selected. Shortening the path would remove the walk to the
    // context and with it that condition, leaving an override indistinguishable from a plain
    // reference.
    return XPathContextualizer.join(first, second, Simplification.NONE);
  }

  @Override
  public PathExpression contextualizePath(final PathExpression absolutePath,
      final PathExpression contextPath) {
    return XPathContextualizer.contextualize(contextPath, absolutePath);
  }

  //#region Indexers ----------------------------------------------------------

  @Override
  public <T extends ScalarExpression> T composeIndexer(SequenceExpression list,
      NumericExpression index, Class<T> type) {
    return Expression.instantiate(
        operandScript(list, Precedence.PRIMARY) + "[" + index.getScript() + "]", type);
  }

  //#endregion Indexers -------------------------------------------------------

  //#region Boolean Expressions -----------------------------------------------


  @Override
  public BooleanExpression composeLogicalAnd(BooleanExpression leftOperand,
      BooleanExpression rightOperand) {
    return Expression.instantiate(operandScript(leftOperand, Precedence.AND) + " and "
        + operandScript(rightOperand, Precedence.COMPARISON), Precedence.AND, BooleanExpression.class);
  }

  @Override
  public BooleanExpression composeLogicalOr(BooleanExpression leftOperand,
      BooleanExpression rightOperand) {
    return Expression.instantiate(operandScript(leftOperand, Precedence.OR) + " or "
        + operandScript(rightOperand, Precedence.AND), Precedence.OR, BooleanExpression.class);
  }

  @Override
  public BooleanExpression composeLogicalNot(BooleanExpression condition) {
    return new BooleanExpression(String.format("not(%s)", condition.getScript()));
  }

  @Override
  public BooleanExpression composeExistsCondition(PathExpression reference) {
    // exists() gives a real boolean. The path alone is true only where its effective boolean
    // value is taken; stored in a variable or passed on, an absent element would be empty, not
    // false.
    return new BooleanExpression("exists(" + reference.getScript() + ")");
  }

  @Override
  public BooleanExpression composeToBooleanConversion(NumericExpression number) {
    return new BooleanExpression("boolean(" + number.getScript() + ")");
  }

  /**
   * EFX 1 uniqueness check - kept for backward compatibility.
   * EFX 2 uses the typed overloads below.
   */
  @Override
  public BooleanExpression composeUniqueValueCondition(PathExpression needle,
      PathExpression haystack) {
    final String x = this.ownVariable("x");
    final String y = this.ownVariable("y");
    return Expression.instantiate("count(for " + x + " in " + needle.getScript() + ", " + y
        + " in " + operandScript(haystack, Precedence.PRIMARY) + "[. = " + x + "] return " + y + ") = 1",
        Precedence.COMPARISON, BooleanExpression.class);
  }

  @Override
  public BooleanExpression composeUniqueValueCondition(StringExpression needle,
      StringSequenceExpression haystack) {
    return composeTypedUniqueValueCondition(needle, haystack);
  }

  @Override
  public BooleanExpression composeUniqueValueCondition(NumericExpression needle,
      NumericSequenceExpression haystack) {
    return composeTypedUniqueValueCondition(needle, haystack);
  }

  @Override
  public BooleanExpression composeUniqueValueCondition(BooleanExpression needle,
      BooleanSequenceExpression haystack) {
    return composeTypedUniqueValueCondition(needle, haystack);
  }

  @Override
  public BooleanExpression composeUniqueValueCondition(DateExpression needle,
      DateSequenceExpression haystack) {
    return composeTypedUniqueValueCondition(needle, haystack);
  }

  @Override
  public BooleanExpression composeUniqueValueCondition(TimeExpression needle,
      TimeSequenceExpression haystack) {
    return composeTypedUniqueValueCondition(needle, haystack);
  }

  @Override
  public BooleanExpression composeUniqueValueCondition(DateTimeExpression needle,
      DateTimeSequenceExpression haystack) {
    return composeTypedUniqueValueCondition(needle, haystack);
  }

  @Override
  public BooleanExpression composeUniqueValueCondition(DurationExpression needle,
      DurationSequenceExpression haystack) {
    return composeTypedUniqueValueCondition(needle, haystack);
  }

  private BooleanExpression composeTypedUniqueValueCondition(final ScalarExpression needle,
      final SequenceExpression haystack) {
    final String n = this.ownVariable("n");
    final String x = this.ownVariable("x");
    return Expression.instantiate("count(for " + n + " in " + needle.getScript() + ", " + x + " in "
        + operandScript(haystack, Precedence.PRIMARY) + "[. = " + n + "] return " + x + ") = 1",
        Precedence.COMPARISON, BooleanExpression.class);
  }

  //#endregion Boolean Expressions ------------------------------------------

  //#region Boolean functions -----------------------------------------------

  @Override
  public BooleanExpression composeContainsCondition(StringExpression haystack,
      StringExpression needle) {
    return new BooleanExpression("contains(" + haystack.getScript() + ", " + needle.getScript() + ")");
  }

  @Override
  public BooleanExpression composeStartsWithCondition(StringExpression text,
      StringExpression startsWith) {
    return new BooleanExpression("starts-with(" + text.getScript() + ", " + startsWith.getScript() + ")");
  }

  @Override
  public BooleanExpression composeEndsWithCondition(StringExpression text,
      StringExpression endsWith) {
    return new BooleanExpression("ends-with(" + text.getScript() + ", " + endsWith.getScript() + ")");
  }

  @Override
  public BooleanExpression composeComparisonOperation(ScalarExpression leftOperand, String operator,
      ScalarExpression rightOperand) {
    if (leftOperand.is(EfxDataType.Duration.class)) {
      // A day-time duration and a year-month duration cannot be compared directly, so both are
      // added to the same moment and the two moments are compared.
      final String t = this.ownVariable("T");
      return new BooleanExpression(
          "boolean(for " + t + " in (" + this.momentForDurationComparison() + ") return (" + t + " + "
              + operandScript(leftOperand, Precedence.MULTIPLICATIVE) + " " + operators.get(operator)
              + " " + t + " + " + operandScript(rightOperand, Precedence.MULTIPLICATIVE) + "))");
    }
    return Expression.instantiate(operandScript(leftOperand, Precedence.ADDITIVE) + " "
        + operators.get(operator) + " " + operandScript(rightOperand, Precedence.ADDITIVE),
        Precedence.COMPARISON, BooleanExpression.class);
  }

  /**
   * Gives the moment that two durations are added to, to be compared. It must have a time: adding
   * hours to a date keeps only the date, so 1 hour and 23 hours would compare as equal.
   *
   * @return the current date and time
   */
  protected String momentForDurationComparison() {
    return "current-dateTime()";
  }

  @Override
  public BooleanExpression composeSequenceEqualFunction(SequenceExpression one,
      SequenceExpression two) {
    return new BooleanExpression("deep-equal(sort(" + one.getScript() + "), sort(" + two.getScript() + "))");
  }

  @Override
  public BooleanExpression composeEmptySequenceCondition(SequenceExpression sequence) {
    return new BooleanExpression("empty(" + sequence.getScript() + ")");
  }

  @Override
  public BooleanExpression composeIsDistinctCondition(SequenceExpression sequence) {
    return Expression.instantiate(
        "count(" + sequence.getScript() + ") = count(distinct-values(" + sequence.getScript() + "))",
        Precedence.COMPARISON, BooleanExpression.class);
  }

  //#endregion Boolean functions ----------------------------------------------

  //#region Numeric functions -------------------------------------------------

  @Override
  public NumericExpression composeCountDuplicatesFunction(final SequenceExpression sequence) {
    return Expression.instantiate(
        "count(" + sequence.getScript() + ") - count(distinct-values(" + sequence.getScript() + "))",
        Precedence.ADDITIVE, NumericExpression.class);
  }

  @Override
  public NumericExpression composeCountOperation(SequenceExpression list) {
    return new NumericExpression("count(" + list.getScript() + ")");
  }

  @Override
  public NumericExpression composeToNumberConversion(StringExpression text) {
    return new NumericExpression("number(" + text.getScript() + ")");
  }

  @Override
  public NumericExpression composeToNumberConversion(BooleanExpression bool) {
    return new NumericExpression("number(" + bool.getScript() + ")");
  }

  @Override
  public NumericExpression composeSumOperation(NumericSequenceExpression nodeSet) {
    return new NumericExpression("sum(" + nodeSet.getScript() + ")");
  }

  @Override
  public NumericExpression composeMinFunction(NumericSequenceExpression list) {
    return new NumericExpression("min(" + list.getScript() + ")");
  }

  @Override
  public NumericExpression composeMaxFunction(NumericSequenceExpression list) {
    return new NumericExpression("max(" + list.getScript() + ")");
  }

  @Override
  public NumericExpression composeAvgFunction(NumericSequenceExpression list) {
    return new NumericExpression("avg(" + list.getScript() + ")");
  }

  @Override
  public NumericExpression composeStringLengthCalculation(StringExpression text) {
    return new NumericExpression("string-length(" + text.getScript() + ")");
  }

  @Override
  public NumericExpression composeYearFunction(DateExpression date) {
    return new NumericExpression("year-from-date(" + date.getScript() + ")");
  }

  @Override
  public NumericExpression composeMonthFunction(DateExpression date) {
    return new NumericExpression("month-from-date(" + date.getScript() + ")");
  }

  @Override
  public NumericExpression composeDayFunction(DateExpression date) {
    return new NumericExpression("day-from-date(" + date.getScript() + ")");
  }

  @Override
  public NumericExpression composeHoursFunction(TimeExpression time) {
    return new NumericExpression("hours-from-time(" + time.getScript() + ")");
  }

  @Override
  public NumericExpression composeMinutesFunction(TimeExpression time) {
    return new NumericExpression("minutes-from-time(" + time.getScript() + ")");
  }

  @Override
  public NumericExpression composeSecondsFunction(TimeExpression time) {
    return new NumericExpression("seconds-from-time(" + time.getScript() + ")");
  }

  @Override
  public NumericExpression composeYearFunction(DateTimeExpression dateTime) {
    return new NumericExpression("year-from-dateTime(" + dateTime.getScript() + ")");
  }

  @Override
  public NumericExpression composeMonthFunction(DateTimeExpression dateTime) {
    return new NumericExpression("month-from-dateTime(" + dateTime.getScript() + ")");
  }

  @Override
  public NumericExpression composeDayFunction(DateTimeExpression dateTime) {
    return new NumericExpression("day-from-dateTime(" + dateTime.getScript() + ")");
  }

  @Override
  public NumericExpression composeHoursFunction(DateTimeExpression dateTime) {
    return new NumericExpression("hours-from-dateTime(" + dateTime.getScript() + ")");
  }

  @Override
  public NumericExpression composeMinutesFunction(DateTimeExpression dateTime) {
    return new NumericExpression("minutes-from-dateTime(" + dateTime.getScript() + ")");
  }

  @Override
  public NumericExpression composeSecondsFunction(DateTimeExpression dateTime) {
    return new NumericExpression("seconds-from-dateTime(" + dateTime.getScript() + ")");
  }

  @Override
  public NumericExpression composeYearsFromDurationFunction(DurationExpression duration) {
    return new NumericExpression("years-from-duration(" + duration.getScript() + ")");
  }

  @Override
  public NumericExpression composeMonthsFromDurationFunction(DurationExpression duration) {
    String d = duration.getScript();
    return new NumericExpression("(years-from-duration(" + d + ") * 12 + months-from-duration(" + d + "))");
  }

  @Override
  public NumericExpression composeDaysFromDurationFunction(DurationExpression duration) {
    return new NumericExpression("days-from-duration(" + duration.getScript() + ")");
  }

  @Override
  public NumericExpression composeAbsFunction(NumericExpression number) {
    return new NumericExpression("abs(" + number.getScript() + ")");
  }

  @Override
  public NumericExpression composeRoundFunction(NumericExpression number) {
    return new NumericExpression("round(" + number.getScript() + ")");
  }

  @Override
  public NumericExpression composeRoundFunction(NumericExpression number, int decimals) {
    return new NumericExpression("round(" + number.getScript() + ", " + decimals + ")");
  }

  @Override
  public NumericExpression composeFloorFunction(NumericExpression number) {
    return new NumericExpression("floor(" + number.getScript() + ")");
  }

  @Override
  public NumericExpression composeCeilingFunction(NumericExpression number) {
    return new NumericExpression("ceiling(" + number.getScript() + ")");
  }

  @Override
  public NumericExpression composeNumericOperation(NumericExpression leftOperand, String operator,
      NumericExpression rightOperand) {
    if (operator.equals("+") || operator.equals("-")) {
      return Expression.instantiate(operandScript(leftOperand, Precedence.ADDITIVE) + " "
          + operators.get(operator) + " " + operandScript(rightOperand, Precedence.MULTIPLICATIVE),
          Precedence.ADDITIVE, NumericExpression.class);
    }
    return Expression.instantiate(operandScript(leftOperand, Precedence.MULTIPLICATIVE) + " "
        + operators.get(operator) + " " + operandScript(rightOperand, Precedence.UNARY),
        Precedence.MULTIPLICATIVE, NumericExpression.class);
  }

  //#endregion Numeric functions ----------------------------------------------

  //#region String functions --------------------------------------------------

  @Override
  public StringExpression composeSubstringExtraction(StringExpression text, NumericExpression start,
      NumericExpression length) {
    return new StringExpression(
        "substring(" + text.getScript() + ", " + start.getScript() + ", " + length.getScript() + ")");
  }

  @Override
  public StringExpression composeSubstringExtraction(StringExpression text,
      NumericExpression start) {
    return new StringExpression("substring(" + text.getScript() + ", " + start.getScript() + ")");
  }

  @Override
  public StringExpression composeSubstringBeforeFunction(StringExpression text,
      StringExpression delimiter) {
    return new StringExpression(
        "substring-before(" + text.getScript() + ", " + delimiter.getScript() + ")");
  }

  @Override
  public StringExpression composeSubstringAfterFunction(StringExpression text,
      StringExpression delimiter) {
    return new StringExpression(
        "substring-after(" + text.getScript() + ", " + delimiter.getScript() + ")");
  }

  @Override
  public StringExpression composeToStringConversion(NumericExpression number) {
    return new StringExpression("string(" + number.getScript() + ")");
  }

  @Override
  public StringExpression composeToStringConversion(BooleanExpression bool) {
    return new StringExpression("string(" + bool.getScript() + ")");
  }

  @Override
  public StringExpression composeToStringConversion(DateExpression date) {
    return new StringExpression("string(" + date.getScript() + ")");
  }

  @Override
  public StringExpression composeToStringConversion(TimeExpression time) {
    return new StringExpression("string(" + time.getScript() + ")");
  }

  @Override
  public StringExpression composeToStringConversion(DateTimeExpression dateTime) {
    return new StringExpression("string(" + dateTime.getScript() + ")");
  }

  @Override
  public StringExpression composeToStringConversion(DurationExpression duration) {
    return new StringExpression("string(" + duration.getScript() + ")");
  }

  @Override
  public StringExpression composeToUpperCaseConversion(StringExpression text) {
    return new StringExpression("upper-case(" + text.getScript() + ")");
  }

  @Override
  public StringExpression composeToLowerCaseConversion(StringExpression text) {
    return new StringExpression("lower-case(" + text.getScript() + ")");
  }

  @Override
  public StringExpression composeNormalizeSpaceFunction(StringExpression text) {
    return new StringExpression("normalize-space(" + text.getScript() + ")");
  }

  @Override
  public StringExpression composeTrimFunction(StringExpression text) {
    return new StringExpression(
        "replace(replace(" + text.getScript() + ", '^\\s+', ''), '\\s+$', '')");
  }

  @Override
  public StringExpression composeTrimLeftFunction(StringExpression text) {
    return new StringExpression("replace(" + text.getScript() + ", '^\\s+', '')");
  }

  @Override
  public StringExpression composeTrimRightFunction(StringExpression text) {
    return new StringExpression("replace(" + text.getScript() + ", '\\s+$', '')");
  }

  @Override
  public StringExpression composePadLeftFunction(StringExpression text, NumericExpression length,
      StringExpression padChar) {
    String len = operandScript(length, Precedence.ADDITIVE);
    String ch = padChar.getScript();
    String i = this.ownVariable("i");
    String s = this.ownVariable("s");
    String padding = "string-join(for " + i + " in 1 to " + len + " return " + ch + ", '')";
    return new StringExpression("(for " + s + " in " + text.getScript()
        + " return concat(substring(" + padding + ", 1, " + len
        + " - string-length(" + s + ")), " + s + "))");
  }

  @Override
  public StringExpression composePadRightFunction(StringExpression text, NumericExpression length,
      StringExpression padChar) {
    String len = operandScript(length, Precedence.ADDITIVE);
    String ch = padChar.getScript();
    String i = this.ownVariable("i");
    String s = this.ownVariable("s");
    String padding = "string-join(for " + i + " in 1 to " + len + " return " + ch + ", '')";
    return new StringExpression("(for " + s + " in " + text.getScript()
        + " return concat(" + s + ", substring(" + padding + ", 1, " + len
        + " - string-length(" + s + "))))");
  }

  @Override
  public StringExpression composeRepeatFunction(StringExpression text, NumericExpression count) {
    final String s = this.ownVariable("s");
    final String i = this.ownVariable("i");
    return new StringExpression("(for " + s + " in " + text.getScript()
        + " return string-join(for " + i + " in 1 to " + operandScript(count, Precedence.ADDITIVE)
        + " return " + s + ", ''))");
  }

  @Override
  public StringExpression composeReplaceFunction(StringExpression text, StringExpression search,
      StringExpression replacement) {
    String s = this.ownVariable("s");
    String t = this.ownVariable("t");
    // Escape regex metacharacters in the search string for literal matching
    String escapedSearch = "replace(" + s + ", '([.\\\\?*+{}\\[\\]()^$|])', '\\\\$1')";
    // Escape replacement-string semantics: \ must become \\, $ must become \$
    // (order matters: escape backslashes first, then dollars)
    String escapedReplacement = "replace(replace(" + replacement.getScript()
        + ", '\\\\', '\\\\\\\\'), '\\$', '\\\\\\$')";
    // Bind text and search to avoid double evaluation; guard against empty search at runtime
    return new StringExpression("(for " + s + " in " + search.getScript() + ", " + t + " in "
        + text.getScript() + " return if (" + s + " = '') then " + t + " else replace(" + t
        + ", " + escapedSearch + ", " + escapedReplacement + "))");
  }

  @Override
  public StringExpression composeReplaceRegexFunction(StringExpression text,
      StringExpression pattern, StringExpression replacement) {
    return new StringExpression(
        "replace(" + text.getScript() + ", " + pattern.getScript() + ", "
            + replacement.getScript() + ")");
  }

  @Override
  public StringExpression composeUrlEncodeFunction(StringExpression text) {
    return new StringExpression("encode-for-uri(" + text.getScript() + ")");
  }

  @Override
  public StringExpression composeCapitalizeFirstFunction(StringExpression text) {
    final String s = this.ownVariable("s");
    return new StringExpression("(for " + s + " in " + text.getScript()
        + " return concat(upper-case(substring(" + s + ", 1, 1)), substring(" + s + ", 2)))");
  }

  @Override
  public StringExpression composeStringConcatenation(List<StringExpression> list) {
    return new StringExpression(
        "concat(" + list.stream().map(i -> i.getScript()).collect(Collectors.joining(", ")) + ")");
  }

  @Override
  public StringExpression composeStringJoin(StringSequenceExpression list, StringExpression separator) {
    return new StringExpression(
        "string-join(" + list.getScript() + ", " + separator.getScript() + ")");
  }

  @Override
  public StringExpression composeNumberFormatting(NumericExpression number,
      StringExpression format) {
        String formatString = format instanceof LiteralExpression ? this.translatorOptions.getDecimalFormat().adaptFormatString(format.getScript()) : format.getScript();
        return new StringExpression("format-number(" + number.getScript() + ", " + formatString + ")");
  }

  @Override
  public StringExpression composeFormatDateShort(DateExpression date) {
    return new StringExpression("format-date(" + date.getScript() + ", '[D01]/[M01]/[Y0001]')");
  }

  @Override
  public StringExpression composeFormatDateMedium(DateExpression date) {
    String lang = this.translatorOptions.getPrimaryLanguage2LetterCode();
    return new StringExpression("format-date(" + date.getScript() + ", '[D01] [MNn,3-3] [Y0001]', '" + lang + "', (), ())");
  }

  @Override
  public StringExpression composeFormatDateLong(DateExpression date) {
    String lang = this.translatorOptions.getPrimaryLanguage2LetterCode();
    return new StringExpression("format-date(" + date.getScript() + ", '[D01] [MNn] [Y0001]', '" + lang + "', (), ())");
  }

  @Override
  public StringExpression composeFormatTimeShort(TimeExpression time) {
    return new StringExpression("format-time(" + time.getScript() + ", '[H01]:[m01] [Z]')");
  }

  @Override
  public StringExpression composeFormatTimeMedium(TimeExpression time) {
    return new StringExpression("format-time(" + time.getScript() + ", '[H01]:[m01]:[s01]')");
  }

  @Override
  public StringExpression composeFormatTimeLong(TimeExpression time) {
    return new StringExpression("format-time(" + time.getScript() + ", '[H01]:[m01]:[s01] [Z]')");
  }

  /**
   * The pattern of the short date followed by that of the short time.
   */
  @Override
  public StringExpression composeFormatDateTimeShort(DateTimeExpression dateTime) {
    return new StringExpression("format-dateTime(" + dateTime.getScript()
        + ", '[D01]/[M01]/[Y0001] [H01]:[m01] [Z]')");
  }

  /**
   * The pattern of the medium date followed by that of the medium time.
   */
  @Override
  public StringExpression composeFormatDateTimeMedium(DateTimeExpression dateTime) {
    String lang = this.translatorOptions.getPrimaryLanguage2LetterCode();
    return new StringExpression("format-dateTime(" + dateTime.getScript()
        + ", '[D01] [MNn,3-3] [Y0001] [H01]:[m01]:[s01]', '" + lang + "', (), ())");
  }

  /**
   * The pattern of the long date followed by that of the long time.
   */
  @Override
  public StringExpression composeFormatDateTimeLong(DateTimeExpression dateTime) {
    String lang = this.translatorOptions.getPrimaryLanguage2LetterCode();
    return new StringExpression("format-dateTime(" + dateTime.getScript()
        + ", '[D01] [MNn] [Y0001] [H01]:[m01]:[s01] [Z]', '" + lang + "', (), ())");
  }

  @Override
  public StringLiteral getStringLiteralFromUnquotedString(String value) {
    return new StringLiteral("'" + value.replace("'", "''") + "'");
  }

  /**
   * Emits a call to {@code efx:preferred-language}, a function of the notice viewer's XSLT runtime
   * library. It returns the identifier of the first language, among those the visualisation
   * prefers, for which the field holds a value.
   *
   * @see #getTextInPreferredLanguage(PathExpression)
   */
  @Override
  public StringExpression getPreferredLanguage(PathExpression fieldReference) {
    return new StringExpression("efx:preferred-language(" + fieldReference.getScript() + ")");
  }

  /**
   * Emits a call to {@code efx:preferred-language-text}, a function of the notice viewer's XSLT
   * runtime library.
   *
   * Both EFX-1 and EFX-2 reach this method, and the function they call relies on a
   * {@code $PREFERRED_LANGUAGES} variable defined by the XSLT. That variable holds the languages
   * used in the visualisation, in order of preference: the visualisation language followed by the
   * notice languages.
   */
  @Override
  public StringExpression getTextInPreferredLanguage(PathExpression fieldReference) {
    return new StringExpression("efx:preferred-language-text(" + fieldReference.getScript() + ")");
  }

  //#endregion String functions -----------------------------------------------

  //#region Date functions ----------------------------------------------------

  @Override
  public DateExpression composeToDateConversion(StringExpression date) {
    return new DateExpression("xs:date(" + date.getScript() + ")");
  }

  @Override
  public DateExpression composeAddition(DateExpression date, DurationExpression duration) {
    return new DateExpression("(" + operandScript(date, Precedence.ADDITIVE) + " + "
        + operandScript(duration, Precedence.MULTIPLICATIVE) + ")");
  }

  @Override
  public DateExpression composeSubtraction(DateExpression date, DurationExpression duration) {
    return new DateExpression("(" + operandScript(date, Precedence.ADDITIVE) + " - "
        + operandScript(duration, Precedence.MULTIPLICATIVE) + ")");
  }

  @Override
  public DateExpression getCurrentDate() {
    return new DateExpression("current-date()");
  }

  //#endregion Date functions -------------------------------------------------

  //#region Time functions ----------------------------------------------------

  @Override
  public TimeExpression composeToTimeConversion(StringExpression time) {
    return new TimeExpression("xs:time(" + time.getScript() + ")");
  }

  @Override
  public TimeExpression getCurrentTime() {
    return new TimeExpression("current-time()");
  }

  //#endregion Time functions -------------------------------------------------

  //#region Date-time functions -----------------------------------------------

  /**
   * The date always loses its timezone first, so that the date-time has the timezone of the time,
   * or none if the time has none. XPath would otherwise stop with an error when the two timezones
   * differ.
   */
  @Override
  public DateTimeExpression composeDateTime(DateExpression date, TimeExpression time) {
    return new DateTimeExpression("dateTime(adjust-date-to-timezone(" + date.getScript()
        + ", ()), " + time.getScript() + ")");
  }

  @Override
  public DateTimeExpression getCurrentDateTime() {
    return new DateTimeExpression("current-dateTime()");
  }

  @Override
  public DateTimeExpression composeToDateTimeConversion(StringExpression text) {
    return new DateTimeExpression("xs:dateTime(" + text.getScript() + ")");
  }

  @Override
  public DateTimeExpression composeAddition(DateTimeExpression dateTime,
      DurationExpression duration) {
    return new DateTimeExpression("(" + operandScript(dateTime, Precedence.ADDITIVE) + " + "
        + operandScript(duration, Precedence.MULTIPLICATIVE) + ")");
  }

  @Override
  public DateTimeExpression composeSubtraction(DateTimeExpression dateTime,
      DurationExpression duration) {
    return new DateTimeExpression("(" + operandScript(dateTime, Precedence.ADDITIVE) + " - "
        + operandScript(duration, Precedence.MULTIPLICATIVE) + ")");
  }

  //#endregion Date-time functions --------------------------------------------

  //#region Duration functions ------------------------------------------------

  @Override
  public DurationExpression composeToDayTimeDurationConversion(StringExpression text) {
    return new DurationExpression("xs:dayTimeDuration(" + text.getScript() + ")");
  }

  @Override
  public DurationExpression composeToDayTimeDurationConversion(DurationExpression duration) {
    return new DurationExpression("xs:dayTimeDuration(" + duration.getScript() + ")");
  }

  @Override
  public DurationExpression composeToYearMonthDurationConversion(StringExpression text) {
    return new DurationExpression("xs:yearMonthDuration(" + text.getScript() + ")");
  }

  @Override
  public DurationExpression composeSubtraction(DateExpression startDate, DateExpression endDate) {
    return new DurationExpression("xs:dayTimeDuration(" + operandScript(endDate, Precedence.ADDITIVE)
        + " " + operators.get("-") + " " + operandScript(startDate, Precedence.MULTIPLICATIVE) + ")");
  }

  @Override
  public DurationExpression composeSubtraction(DateTimeExpression start, DateTimeExpression end) {
    return new DurationExpression("xs:dayTimeDuration(" + operandScript(end, Precedence.ADDITIVE)
        + " " + operators.get("-") + " " + operandScript(start, Precedence.MULTIPLICATIVE) + ")");
  }

  @Override
  public DurationExpression composeMultiplication(NumericExpression number,
      DurationExpression duration) {
    return new DurationExpression("(" + operandScript(number, Precedence.MULTIPLICATIVE) + " * "
        + operandScript(duration, Precedence.UNARY) + ")");
  }

  @Override
  public NumericExpression composeDivision(DurationExpression dividend,
      DurationExpression divisor) {
    return new NumericExpression("(" + operandScript(dividend, Precedence.MULTIPLICATIVE) + " div "
        + operandScript(divisor, Precedence.UNARY) + ")");
  }

  @Override
  public DurationExpression composeAddition(DurationExpression left, DurationExpression right) {
    return new DurationExpression("(" + operandScript(left, Precedence.ADDITIVE) + " + "
        + operandScript(right, Precedence.MULTIPLICATIVE) + ")");
  }

  @Override
  public DurationExpression composeSubtraction(DurationExpression left, DurationExpression right) {
    return new DurationExpression("(" + operandScript(left, Precedence.ADDITIVE) + " - "
        + operandScript(right, Precedence.MULTIPLICATIVE) + ")");
  }


  @Override
  public <T extends SequenceExpression> T composeDistinctValuesFunction(
      T list, Class<T> listType) {
    return Expression.instantiate("distinct-values(" + list.getScript() + ")", listType);
  }

  @Override
  public <T extends SequenceExpression> T composeGetDuplicatesFunction(
      final T list, final Class<T> listType) {
    final String v = this.ownVariable("v");
    return Expression.instantiate(
        "for " + v + " in distinct-values(" + list.getScript() + ") return if (count("
            + operandScript(list, Precedence.PRIMARY) + "[. = " + v + "]) > 1) then " + v + " else ()",
        Precedence.PREFIX, listType);
  }

  @Override
  public <T extends SequenceExpression> T composeUnionFunction(T listOne,
      T listTwo, Class<T> listType) {
    return Expression
        .instantiate("distinct-values((" + listOne.getScript() + ", " + listTwo.getScript() + "))", listType);
  }

  @Override
  public <T extends SequenceExpression> T composeIntersectFunction(T listOne, T listTwo, Class<T> listType) {
    if (NodeSequencePath.class.isAssignableFrom(listType)) {
      return Expression.instantiate("(" + listOne.getScript() + ") intersect (" + listTwo.getScript() + ")", listType);
    }
    final String l1 = this.ownVariable("L1");
    final String l2 = this.ownVariable("L2");
    return Expression.instantiate("distinct-values(for " + l1 + " in " + listOne.getScript()
        + " return if (some " + l2 + " in " + listTwo.getScript()
        + " satisfies " + l1 + " = " + l2 + ") then " + l1 + " else ())", listType);
  }

  @Override
  public <T extends SequenceExpression> T composeExceptFunction(T listOne, T listTwo, Class<T> listType) {
    final String l1 = this.ownVariable("L1");
    final String l2 = this.ownVariable("L2");
    return Expression.instantiate("distinct-values(for " + l1 + " in " + listOne.getScript()
        + " return if (every " + l2 + " in " + listTwo.getScript()
        + " satisfies " + l1 + " != " + l2 + ") then " + l1 + " else ())", listType);
  }

  @Override
  public <T extends SequenceExpression> T composeSortFunction(T list, Class<T> listType) {
    return Expression.instantiate("sort(" + list.getScript() + ")", listType);
  }

  @Override
  public <T extends SequenceExpression> T composeReverseFunction(T list, Class<T> listType) {
    return Expression.instantiate("reverse(" + list.getScript() + ")", listType);
  }

  @Override
  public <T extends SequenceExpression> T composeSubsequenceFunction(T list,
      NumericExpression start, Class<T> listType) {
    return Expression.instantiate(
        "subsequence(" + list.getScript() + ", " + start.getScript() + ")", listType);
  }

  @Override
  public <T extends SequenceExpression> T composeSubsequenceFunction(T list,
      NumericExpression start, NumericExpression length, Class<T> listType) {
    return Expression.instantiate(
        "subsequence(" + list.getScript() + ", " + start.getScript() + ", " + length.getScript()
            + ")",
        listType);
  }

  @Override
  public NumericExpression composeIndexOfFunction(SequenceExpression list,
      ScalarExpression value) {
    return new NumericExpression(
        "index-of(" + list.getScript() + ", " + value.getScript() + ")[1]");
  }

  @Override
  public NumericExpression composeIndexOfSubstringFunction(StringExpression text,
      StringExpression substring) {
    final String s = this.ownVariable("s");
    final String sub = this.ownVariable("sub");
    return new NumericExpression("(for " + s + " in " + text.getScript() + ", " + sub + " in "
        + substring.getScript() + " return if (contains(" + s + ", " + sub + "))"
        + " then string-length(substring-before(" + s + ", " + sub + ")) + 1 else 0)");
  }

  @Override
  public StringSequenceExpression composeSplitFunction(StringExpression text,
      StringExpression delimiter) {
    // XPath's tokenize() uses regex, so we escape regex metacharacters in the delimiter
    // to ensure literal matching.
    String escapedDelim =
        "replace(" + delimiter.getScript() + ", '([.\\\\?*+{}\\[\\]()^$|])', '\\\\$1')";
    return new StringSequenceExpression("tokenize(" + text.getScript() + ", " + escapedDelim + ")");
  }

  //#endregion Duration functions ---------------------------------------------

  @Override
  public <T extends TypedExpression> T composeFunctionInvocation(String functionName, List<? extends TypedExpression> parameters,
      Class<T> type) {
    String namespace = translatorOptions.getUserDefinedFunctionNamespace();
    String qualifiedFunctionName = (namespace != null && !namespace.isEmpty())
        ? namespace + ":" + functionName
        : functionName;
    return Expression.instantiate(qualifiedFunctionName + "(" + parameters.stream().map(p -> p.getScript()).collect(Collectors.joining(", ")) + ")", type);
  }

  @Override
  public NumericExpression composeDynamicFunction(String endpointName, String apiName,
      List<? extends TypedExpression> arguments) {
    // The query string is built here, once, for every engine: each argument is converted to the
    // text form of its type, keeps its position (arg1, arg2...), and a sequence is sent as the same
    // argument repeated once per item. efx:call-api only appends it to the URL.
    StringJoiner parts = new StringJoiner(", ");
    for (int i = 0; i < arguments.size(); i++) {
      parts.add(composeDynamicFunctionArgument("arg" + (i + 1), arguments.get(i)));
    }
    String query = arguments.isEmpty() ? "''" : "string-join((" + parts + "), '&')";

    // Wrapped in number() so that the type is known before evaluation. Without it,
    // ph-schematron evaluates the call twice (first as a node set, then as a number).
    return new NumericExpression(
        "number(efx:call-api('" + endpointName + "', '" + apiName + "', " + query + "))");
  }

  /**
   * The query string part of one argument of a dynamic function call, such as
   * {@code arg2=29&arg2=33}. An absent value is sent empty ({@code arg2=}).
   */
  private static String composeDynamicFunctionArgument(String name, TypedExpression argument) {
    String values = composeDynamicFunctionArgumentValues(argument);
    if (argument instanceof SequenceExpression) {
      return "(if (exists(" + values + ")) then string-join(for $__value in " + values
          + " return concat('" + name + "=', encode-for-uri($__value)), '&') else '" + name + "=')";
    }
    return "concat('" + name + "=', encode-for-uri((" + values + ", '')[1]))";
  }

  /**
   * The text form of each value of an argument, as fixed by the dynamic rules API: text as is,
   * true or false, canonical decimal numbers, and dates, times and durations as their ISO 8601
   * representation. A value that cannot be converted is sent empty.
   */
  private static String composeDynamicFunctionArgumentValues(TypedExpression argument) {
    String script = "(" + argument.getScript() + ")";
    if (argument.is(EfxDataType.Number.class)) {
      // Numbers read from a notice are doubles. Casting one straight to xs:decimal would expose its
      // binary value (9999999.99 becomes 9999999.99000000022351741790771484375), so the shortest
      // form that identifies the double is taken instead (its string, such as "9.99999999E6"),
      // and its exponent applied in decimal arithmetic, which is exact. NaN and INF are sent empty.
      String powerOfTen = "(if ($__exponent >= 0)"
          + " then xs:decimal(concat('1', string-join(for $__i in 1 to $__exponent return '0', '')))"
          + " else xs:decimal(concat('0.', string-join(for $__i in 2 to -$__exponent return '0', ''), '1')))";
      return "(for $__value in " + script + " return"
          + " if ($__value = $__value and abs($__value) != xs:double('INF'))"
          + " then (for $__text in string($__value) return"
          + " if (contains($__text, 'E'))"
          + " then (for $__exponent in xs:integer(substring-after($__text, 'E')) return"
          + " string(xs:decimal(substring-before($__text, 'E')) * " + powerOfTen + "))"
          + " else string(xs:decimal($__text)))"
          + " else '')";
    }
    if (argument.is(EfxDataType.Boolean.class)) {
      // boolean() for each value: ph-schematron holds a boolean variable as the number 0 or 1.
      // An absent indicator stays empty.
      return "(for $__value in " + script + " return string(boolean($__value)))";
    }
    if (argument.is(EfxDataType.String.class)) {
      return script;
    }
    return "(for $__value in " + script + " return string($__value))";
  }

  //#region Helpers -----------------------------------------------------------

  /**
   * Gives the script of an operand as an operation places it: in parentheses where the operand
   * binds looser than its place allows, so that XPath groups the operand as the EFX expression
   * does. XPath requires of an operand:
   * <ul>
   * <li>of a comparison, an addition or anything tighter: comparisons do not chain, so
   * {@code 1 = 1 = true()} is not XPath;</li>
   * <li>on the left of {@code and}, {@code or}, an addition or a multiplication, the same
   * precedence as the operation or a tighter one; on its right, a tighter one;</li>
   * <li>before a predicate, an index or a path step, no operation at all.</li>
   * </ul>
   * An argument of a function, an item of a list, and the parts of {@code for}, {@code some},
   * {@code every} and {@code if} take any operand.
   *
   * @param operand the operand
   * @param required the precedence its place requires
   * @return the script of the operand, in parentheses where needed
   * @see #operandScript(Expression, Precedence)
   */
  protected static String operand(final Expression operand, final Precedence required) {
    return operand.getPrecedence().bindsAtLeast(required) ? operand.getScript()
        : "(" + operand.getScript() + ")";
  }

  /**
   * Gives the script of an operand as this generator places it. Every operation of the generator
   * places its operands through this method, which applies {@link #operand(Expression,
   * Precedence)}. The EFX-1 generator overrides it to write its operands as it always has,
   * without these parentheses. An operation should call this method rather than
   * {@link #operand(Expression, Precedence)}, so that a subclass can change the placement.
   *
   * @param operand the operand
   * @param required the precedence its place requires
   * @return the script of the operand, in parentheses where this generator needs them
   */
  protected String operandScript(final Expression operand, final Precedence required) {
    return operand(operand, required);
  }

  /**
   * Names a variable that the XPath binds for its own use, such as the variable of the
   * {@code for} that a function is translated to. The names start with {@code __}, which EFX-2
   * reserves, so that they cannot hide a variable of an EFX-2 program. The EFX-1 generator
   * overrides this method to keep the names that EFX-1 translations have always used.
   *
   * @param name The variable's name without the prefix, such as {@code "L1"}.
   * @return The variable as the XPath writes it, such as {@code "$__L1"}.
   */
  protected String ownVariable(final String name) {
    return "$__" + name;
  }

  private String quoted(final String text) {
    return "'" + text.replaceAll("\"", "").replaceAll("'", "") + "'";
  }

  /**
   * Converts an EFX string literal to a valid XPath string literal.
   *
   * EFX uses backslash escaping for quotes ({@code \'} or {@code \"}), while XPath uses
   * quote doubling ({@code ''} or {@code ""}). Other backslash sequences (e.g. regex
   * escapes like {@code \d}, {@code \w}) are passed through unchanged.
   *
   * A backslash and the character after it are read as one pair, as the lexer of the grammar
   * reads them. So the second backslash of {@code \\} is never taken for the start of a new
   * sequence: {@code 'a\\"b'} keeps both backslashes and the double quote.
   */
  protected static String efxToXPathLiteral(String efxLiteral) {
    if (efxLiteral == null || efxLiteral.length() < 2) {
      return efxLiteral;
    }

    char delimiter = efxLiteral.charAt(0);
    String content = efxLiteral.substring(1, efxLiteral.length() - 1);

    StringBuilder result = new StringBuilder();
    result.append(delimiter);
    for (int i = 0; i < content.length(); i++) {
      char c = content.charAt(i);
      if (c == '\\' && i + 1 < content.length()) {
        char next = content.charAt(i + 1);
        if (next == '\'' || next == '"') {
          if (next == delimiter) {
            result.append(delimiter);
            result.append(delimiter);
          } else {
            result.append(next);
          }
        } else {
          result.append(c);
          result.append(next);
        }
        i++;
      } else {
        result.append(c);
      }
    }
    result.append(delimiter);
    return result.toString();
  }

  /**
   * Writes a duration literal in weeks as the same duration in days, keeping its sign: {@code -P2W}
   * gives {@code -P14D}. XPath has no duration in weeks. The days are counted without a size limit,
   * so that a very large number of weeks gives the exact number of days, which an XPath processor
   * such as Saxon then rejects as too large, rather than a number that has wrapped around.
   *
   * @param literal a duration literal in weeks, such as {@code P2W} or {@code -P2W}
   * @return the same duration in days, in ISO 8601 form
   */
  private String daysOfWeeksLiteral(final String literal) {
    final BigInteger days = this.getWeeksFromDurationLiteral(literal).multiply(DAYS_IN_A_WEEK);
    return (literal.startsWith("-") ? "-" : "") + "P" + days + "D";
  }

  private BigInteger getWeeksFromDurationLiteral(final String literal) {
    Matcher weeksMatcher = Pattern.compile("(?<=\\D)\\d+(?=W)").matcher(literal);
    return weeksMatcher.find() ? new BigInteger(weeksMatcher.group()) : BigInteger.ZERO;
  }

  //#endregion Helpers --------------------------------------------------------
}
